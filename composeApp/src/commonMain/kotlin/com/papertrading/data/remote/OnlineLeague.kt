package com.papertrading.data.remote

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import com.papertrading.util.nowMillis
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** The result of reserving a handle. */
sealed interface HandleClaim {
    data object Claimed : HandleClaim
    data object Taken : HandleClaim
    data class Failed(val message: String) : HandleClaim
}

sealed interface OnlineStatus {
    /** No Firebase config in this build: the league is local to the device. */
    data object Disabled : OnlineStatus
    data object Connecting : OnlineStatus
    data class Online(val players: Int) : OnlineStatus
    data class Error(val message: String) : OnlineStatus
}

/** A trade as shared publicly (compact field names keep bandwidth low). */
@Serializable
data class RemoteTrade(
    val id: String,
    val symbol: String,
    val side: String,
    val qty: Int,
    val price: Double,
    val ts: Long,
    val pnl: Double = 0.0,
    val cost: Double = 0.0,
    val pv: Double = 0.0,
)

/** A player's public league card, stored at `/players/{uid}`. */
@Serializable
data class RemotePlayer(
    val displayName: String,
    val handle: String,
    val emoji: String,
    val shape: Int = 0,
    val hue: Float = 0f,
    val bio: String = "",
    val rating: Int,
    val reward: Int = 0,
    val risk: Int = 0,
    val consistency: Int = 0,
    /** The player's current league (Tier name). */
    val tier: String = "BRONZE",
    val closedTrades: Int = 0,
    val totalTrades: Int = 0,
    val totalReturn: Double = 0.0,
    val maxDrawdown: Double = 0.0,
    val winRate: Double = 0.0,
    val equity: Double = 0.0,
    val startingBalance: Double = 10_000.0,
    val runNumber: Int = 1,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    /** League week this card's weekly fields belong to. */
    val week: Long = -1,
    val weeklyScore: Int = 0,
    val weeklyReturn: Double = 0.0,
    val weeklyClosed: Int = 0,
    /** When the player joined this week's league (stable ordering for splitting large leagues into groups). */
    val joinedAt: Long = 0,
    /** Most recent fills, newest last. */
    val trades: List<RemoteTrade> = emptyList(),
)

/**
 * The shared, cross-device league on Firebase (free Spark plan): anonymous auth + Realtime
 * Database. Each device publishes its card twice – `players/{uid}` (all-time board) and
 * `leagues/{week}/{league}/{uid}` (this week's league) – plus a tiny change index,
 * `leagueIndex/{week}/{league}/{uid} = updatedAt`, all in one atomic write.
 *
 * Its own league-week is checked every [pollMillis] (a minute) without holding a connection open,
 * so the Spark plan's 100-connection cap doesn't limit players. Each check reads only the index
 * (a few bytes per player), then downloads just the cards that changed; everything else comes
 * from the local copy, so the full cards (including latest trades for the live feed) stay
 * available at a fraction of the bandwidth. The all-time board and other leagues are one-off reads.
 *
 * Note: the Spark plan has no server code, so scores are computed on-device and trusted; the
 * database rules only validate shape, ownership and ranges.
 */
class OnlineLeague(
    private val config: FirebaseConfig?,
    private val scope: CoroutineScope,
    storedSession: () -> FirebaseSession?,
    onSession: (FirebaseSession) -> Unit,
    private val clock: () -> Long = ::nowMillis,
    /** How often this device's league-week is checked for changes. */
    private val pollMillis: Long = POLL_MILLIS,
    client: HttpClient = HttpClient {
        install(HttpTimeout) {
            requestTimeoutMillis = 30_000
        }
    },
) {
    private val auth = config?.takeIf { it.isComplete }?.let {
        FirebaseAuth(client, it.apiKey, storedSession, onSession, clock, authBaseUrl = it.authBaseUrl, tokenBaseUrl = it.tokenBaseUrl)
    }
    private val db = config?.takeIf { it.isComplete }?.let { cfg ->
        RealtimeDatabase(client, cfg.databaseBaseUrl, { force -> auth!!.idToken(force) }, cfg.databaseNamespace)
    }

    private val _status = MutableStateFlow<OnlineStatus>(if (db == null) OnlineStatus.Disabled else OnlineStatus.Connecting)
    val status: StateFlow<OnlineStatus> = _status.asStateFlow()

    private val _leaguePlayers = MutableStateFlow<Map<String, RemotePlayer>>(emptyMap())

    /** Other real players in this device's league this week (checked every minute), keyed by uid. */
    val leaguePlayers: StateFlow<Map<String, RemotePlayer>> = _leaguePlayers.asStateFlow()

    private val _allTimePlayers = MutableStateFlow<Map<String, RemotePlayer>>(emptyMap())

    /** The top real players by career rating (refreshed periodically), excluding this device. */
    val allTimePlayers: StateFlow<Map<String, RemotePlayer>> = _allTimePlayers.asStateFlow()

    private val _newTrades = MutableSharedFlow<Pair<String, RemoteTrade>>(extraBufferCapacity = 64)

    /** Trades by other real players in this league as they're published: (uid, trade). */
    val newTrades: SharedFlow<Pair<String, RemoteTrade>> = _newTrades.asSharedFlow()

    val uid: String? get() = auth?.uid

    private val seenTrades = HashSet<String>()
    private val watched = MutableStateFlow<Pair<Long, String>?>(null)

    /** Checks `leagues/{week}/{league}` every [pollMillis], switching when the league or week changes. */
    fun start() {
        val database = db ?: return
        scope.launch {
            watched.filterNotNull().collectLatest { (week, league) ->
                _leaguePlayers.value = emptyMap()
                seenTrades.clear()
                val cache = LeagueCache()
                while (true) {
                    runCatching { poll(database, week, league, cache) }
                        .onSuccess { onLeague(cache.players) }
                        .onFailure { _status.value = OnlineStatus.Error(it.message ?: "Couldn't reach the league") }
                    delay(pollMillis)
                }
            }
        }
        scope.launch {
            while (true) {
                refreshAllTime()
                delay(ALL_TIME_REFRESH_MILLIS)
            }
        }
    }

    fun watchLeague(week: Long, league: String) {
        watched.value = week to league
    }

    /** Cards already downloaded for the watched league-week, with the index time they were current at. */
    private class LeagueCache {
        val updatedAt = HashMap<String, Long>()
        val players = HashMap<String, RemotePlayer>()
    }

    /**
     * One check: read the change index, then download only the cards whose time moved. When
     * many changed at once (first load, a busy minute), one read of the whole league-week is
     * cheaper than many single reads.
     */
    private suspend fun poll(database: RealtimeDatabase, week: Long, league: String, cache: LeagueCache) {
        val index = (database.get("leagueIndex/$week/$league") as? JsonObject).orEmpty()
            .mapNotNull { (uid, ts) -> (ts as? JsonPrimitive)?.content?.toLongOrNull()?.let { uid to it } }
            .toMap()
        // Players who left the league-week (deleted profile, new run in another league).
        (cache.players.keys - index.keys).forEach { cache.players.remove(it); cache.updatedAt.remove(it) }
        val changed = index.filter { (uid, ts) -> (cache.updatedAt[uid] ?: Long.MIN_VALUE) < ts }
        if (changed.isEmpty()) return
        val fetched = if (changed.size > FULL_READ_THRESHOLD || cache.players.isEmpty()) {
            parse(database.get("leagues/$week/$league")).filterKeys { it in changed }
        } else {
            changed.keys.mapNotNull { uid ->
                val element = database.get("leagues/$week/$league/$uid")
                runCatching { uid to RealtimeDatabase.json.decodeFromJsonElement(RemotePlayer.serializer(), element) }.getOrNull()
            }.toMap()
        }
        fetched.forEach { (uid, player) ->
            cache.players[uid] = player
            cache.updatedAt[uid] = changed.getValue(uid)
        }
    }

    private fun parse(tree: JsonElement): Map<String, RemotePlayer> =
        (tree as? JsonObject).orEmpty().mapNotNull { (uid, element) ->
            runCatching { uid to RealtimeDatabase.json.decodeFromJsonElement(RemotePlayer.serializer(), element) }.getOrNull()
        }.toMap()

    private fun onLeague(players: Map<String, RemotePlayer>) {
        val parsed = players.toMap()
        val others = parsed.filterKeys { it != auth?.uid }
        // Surface trades we haven't seen yet. On first load only recent ones, so the feed isn't flooded.
        val firstLoad = seenTrades.isEmpty()
        val now = clock()
        others.forEach { (uid, player) ->
            player.trades.forEach { trade ->
                if (seenTrades.add("$uid/${trade.id}") && (!firstLoad || now - trade.ts < RECENT_TRADE_MILLIS)) {
                    _newTrades.tryEmit(uid to trade)
                }
            }
        }
        _leaguePlayers.value = others
        _status.value = OnlineStatus.Online(players = parsed.size)
    }

    /** Re-reads the all-time top players (one request, not a stream). */
    suspend fun refreshAllTime() {
        val database = db ?: return
        runCatching {
            database.get("players", listOf("orderBy" to "\"rating\"", "limitToLast" to "$TOP_PLAYERS"))
        }.onSuccess { tree ->
            _allTimePlayers.value = parse(tree).filterKeys { it != auth?.uid }
            if (_status.value !is OnlineStatus.Online) _status.value = OnlineStatus.Online(players = 0)
        }.onFailure { _status.value = OnlineStatus.Error(it.message ?: "Couldn't load the league") }
    }

    /** One-off read of another league's players for a week (browsing). Empty when offline. */
    suspend fun fetchLeague(week: Long, league: String): Map<String, RemotePlayer> = fetchLeagueOrNull(week, league).orEmpty()

    /**
     * Like [fetchLeague], but null when the league couldn't be read, so week settlement can wait
     * instead of ranking the player against nobody. Empty (not null) when this build has no online league.
     */
    suspend fun fetchLeagueOrNull(week: Long, league: String): Map<String, RemotePlayer>? {
        val database = db ?: return emptyMap()
        return runCatching { parse(database.get("leagues/$week/$league")).filterKeys { it != auth?.uid } }.getOrNull()
    }

    /** This device's player id, signing up anonymously on first use. */
    private suspend fun ensureUid(): String? = auth?.uid ?: run {
        auth?.idToken()
        auth?.uid
    }

    /**
     * Handles reserved by real players that start with [prefix] (one keyed range read), or null
     * when the league couldn't be reached. Empty when this build has no online league.
     */
    suspend fun handlesStartingWith(prefix: String): Set<String>? {
        val database = db ?: return emptySet()
        if (prefix.isEmpty()) return emptySet()
        return runCatching {
            ensureUid()
            val tree = database.get(
                "handles",
                listOf("orderBy" to "\"\$key\"", "startAt" to "\"$prefix\"", "endAt" to "\"$prefix\uf8ff\""),
            )
            (tree as? JsonObject)?.keys.orEmpty()
        }.getOrNull()
    }

    /**
     * Reserves [handle] for this player (`handles/{handle} = uid`). The rules only allow writing a
     * free handle (or one this player already holds), so of two players racing, one gets [HandleClaim.Taken].
     * Releases [release] (a handle this player held before) once the new one is theirs.
     */
    suspend fun claimHandle(handle: String, release: String? = null): HandleClaim {
        val database = db ?: return HandleClaim.Claimed
        val uid = runCatching { ensureUid() }.getOrNull() ?: return HandleClaim.Failed("Couldn't reach the league")
        val written = runCatching { database.put("handles/$handle", JsonPrimitive(uid)) }
        if (written.isFailure) {
            // Refused: someone else holds it. Or the request failed: say so rather than guess.
            val owner = runCatching { (database.get("handles/$handle") as? JsonPrimitive)?.takeIf { it.isString }?.content }
            return when {
                owner.isFailure -> HandleClaim.Failed("Couldn't check the handle. Try again.")
                owner.getOrNull() == uid -> HandleClaim.Claimed
                owner.getOrNull() != null -> HandleClaim.Taken
                else -> HandleClaim.Failed("Couldn't check the handle. Try again.")
            }
        }
        if (release != null && release != handle) runCatching { database.delete("handles/$release") }
        return HandleClaim.Claimed
    }

    /** Publishes this device's card: the all-time card and this week's league card. */
    suspend fun publish(player: RemotePlayer) {
        val database = db ?: return
        val uid = ensureUid() ?: return
        val json = RealtimeDatabase.json.encodeToJsonElement(RemotePlayer.serializer(), player)
        // One atomic write: the all-time card, this week's league card and its change-index entry.
        database.patch(
            buildMap {
                put("players/$uid", json)
                if (player.week >= 0) {
                    put("leagues/${player.week}/${player.tier}/$uid", json)
                    put("leagueIndex/${player.week}/${player.tier}/$uid", JsonPrimitive(player.updatedAt))
                }
            },
        )
    }

    /** Removes this device's cards and frees its [handle] (profile deleted). */
    suspend fun remove(week: Long, league: String, handle: String? = null) {
        val database = db ?: return
        val uid = auth?.uid ?: return
        database.patch(
            buildMap {
                put("players/$uid", JsonNull)
                if (handle != null) put("handles/$handle", JsonNull)
                if (week >= 0) {
                    put("leagues/$week/$league/$uid", JsonNull)
                    put("leagueIndex/$week/$league/$uid", JsonNull)
                }
            },
        )
    }

    companion object {
        const val TOP_PLAYERS = 100
        private const val ALL_TIME_REFRESH_MILLIS = 5 * 60_000L
        const val MAX_PUBLISHED_TRADES = 5
        private const val RECENT_TRADE_MILLIS = 15 * 60_000L

        /** League-week check interval: every minute, as the owner asked. */
        const val POLL_MILLIS = 60_000L

        /** Above this many changed cards in one check, read the whole league-week in one request. */
        private const val FULL_READ_THRESHOLD = 6
    }
}
