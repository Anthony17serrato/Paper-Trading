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
    /** Most recent fills, newest last. */
    val trades: List<RemoteTrade> = emptyList(),
)

/**
 * The shared, cross-device league on Firebase (free Spark plan): anonymous auth + Realtime
 * Database. Each device publishes its player card and listens to one stream of the top players,
 * which also carries their latest trades for the live feed (one connection per device).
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

    private val _players = MutableStateFlow<Map<String, RemotePlayer>>(emptyMap())

    /** Other real players (excluding this device's own card), keyed by uid. */
    val players: StateFlow<Map<String, RemotePlayer>> = _players.asStateFlow()

    private val _newTrades = MutableSharedFlow<Pair<String, RemoteTrade>>(extraBufferCapacity = 64)

    /** Trades by other real players as they're published: (uid, trade). */
    val newTrades: SharedFlow<Pair<String, RemoteTrade>> = _newTrades.asSharedFlow()

    val uid: String? get() = auth?.uid

    private val seenTrades = HashSet<String>()

    fun start() {
        val database = db ?: return
        scope.launch {
            database.stream(
                path = "players",
                params = listOf("orderBy" to "\"rating\"", "limitToLast" to "$TOP_PLAYERS"),
                onError = { _status.value = OnlineStatus.Error(it) },
            ).collect { tree -> onPlayers(tree) }
        }
    }

    private fun onPlayers(tree: JsonElement) {
        val me = auth?.uid
        val parsed = (tree as? JsonObject).orEmpty().mapNotNull { (uid, element) ->
            runCatching { uid to RealtimeDatabase.json.decodeFromJsonElement(RemotePlayer.serializer(), element) }.getOrNull()
        }.toMap()
        val others = parsed.filterKeys { it != me }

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
        _players.value = others
        _status.value = OnlineStatus.Online(players = parsed.size)
    }

    /** Publishes (or replaces) this device's player card. */
    suspend fun publish(player: RemotePlayer) {
        val database = db ?: return
        val uid = auth?.uid ?: run {
            auth?.idToken() // Signs up on first use.
            auth?.uid
        } ?: return
        database.put("players/$uid", RealtimeDatabase.json.encodeToJsonElement(RemotePlayer.serializer(), player))
    }

    /** Removes this device's card (profile deleted). */
    suspend fun remove() {
        val database = db ?: return
        val uid = auth?.uid ?: return
        database.delete("players/$uid")
    }

    companion object {
        const val TOP_PLAYERS = 100
        const val MAX_PUBLISHED_TRADES = 5
        private const val RECENT_TRADE_MILLIS = 15 * 60_000L
    }
}
