package com.papertrading.data.remote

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
 * `leagues/{week}/{league}/{uid}` (this week's league) – and keeps one stream open: its own
 * league-week, which also carries those players' latest trades for the live feed. The all-time
 * board and other leagues are read with one-off requests.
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
    client: HttpClient = HttpClient {
        install(HttpTimeout) {
            // Streams stay open indefinitely; the server sends keep-alives about every 30s.
            socketTimeoutMillis = 120_000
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

    /** Other real players in this device's league this week (live stream), keyed by uid. */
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

    /** Streams `leagues/{week}/{league}` – one connection per device – switching when the league or week changes. */
    fun start() {
        val database = db ?: return
        scope.launch {
            watched.filterNotNull().collectLatest { (week, league) ->
                _leaguePlayers.value = emptyMap()
                seenTrades.clear()
                database.stream(
                    path = "leagues/$week/$league",
                    onError = { _status.value = OnlineStatus.Error(it) },
                ).collect { tree -> onLeague(tree) }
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

    private fun parse(tree: JsonElement): Map<String, RemotePlayer> =
        (tree as? JsonObject).orEmpty().mapNotNull { (uid, element) ->
            runCatching { uid to RealtimeDatabase.json.decodeFromJsonElement(RemotePlayer.serializer(), element) }.getOrNull()
        }.toMap()

    private fun onLeague(tree: JsonElement) {
        val parsed = parse(tree)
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
    suspend fun fetchLeague(week: Long, league: String): Map<String, RemotePlayer> {
        val database = db ?: return emptyMap()
        return runCatching { parse(database.get("leagues/$week/$league")).filterKeys { it != auth?.uid } }.getOrDefault(emptyMap())
    }

    /** Publishes this device's card: the all-time card and this week's league card. */
    suspend fun publish(player: RemotePlayer) {
        val database = db ?: return
        val uid = auth?.uid ?: run {
            auth?.idToken() // Signs up on first use.
            auth?.uid
        } ?: return
        val json = RealtimeDatabase.json.encodeToJsonElement(RemotePlayer.serializer(), player)
        database.put("players/$uid", json)
        if (player.week >= 0) database.put("leagues/${player.week}/${player.tier}/$uid", json)
    }

    /** Removes this device's cards (profile deleted). */
    suspend fun remove(week: Long, league: String) {
        val database = db ?: return
        val uid = auth?.uid ?: return
        database.delete("players/$uid")
        if (week >= 0) database.delete("leagues/$week/$league/$uid")
    }

    companion object {
        const val TOP_PLAYERS = 100
        private const val ALL_TIME_REFRESH_MILLIS = 5 * 60_000L
        const val MAX_PUBLISHED_TRADES = 5
        private const val RECENT_TRADE_MILLIS = 15 * 60_000L
    }
}
