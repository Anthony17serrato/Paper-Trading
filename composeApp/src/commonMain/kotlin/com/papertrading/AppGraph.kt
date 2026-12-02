package com.papertrading

import com.papertrading.data.NetworkMonitor
import com.papertrading.data.AppHandles
import com.papertrading.data.HandleRegistry
import kotlinx.coroutines.flow.combine
import io.ktor.client.plugins.HttpTimeout
import com.papertrading.data.feed.FeedMarketData
import com.papertrading.data.feed.FeedClient
import com.papertrading.data.feed.AiLeague
import com.papertrading.data.Connectivity
import com.papertrading.data.LeaderboardRepository
import com.papertrading.data.StateStore
import com.papertrading.data.TradingRepository
import io.ktor.client.HttpClient
import com.papertrading.data.remote.FirebaseConfig
import com.papertrading.data.remote.OnlineLeague
import com.papertrading.data.SessionState
import com.papertrading.domain.LeagueCalendar
import com.papertrading.domain.LeagueResult
import com.papertrading.util.nowMillis
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Process-wide dependency graph. Lives as long as the process so the market and league keep
 * refreshing across configuration changes on Android.
 *
 * The app needs a connection: prices, charts and AI come only from the shared feed
 * ([AppConfig.FEED_BASE_URL]), and [connectivity] tells the UI when it can't be reached.
 */
class AppGraph private constructor(storageDirectory: String, feedHttp: HttpClient, network: NetworkMonitor?, onlineLeague: Boolean) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Whether the app can reach the internet (the platform's network, followed while in the foreground). */
    val connectivity = Connectivity(network, scope)
    private val feed = FeedClient(AppConfig.FEED_BASE_URL, feedHttp, connectivity, ::nowMillis)

    val trading: TradingRepository = TradingRepository(StateStore(storageDirectory), { market }, scope)

    /** Real prices, ~15 minutes delayed, from the shared feed. */
    val market: FeedMarketData = FeedMarketData(
        feed = feed,
        connectivity = connectivity,
        interest = combine(trading.settings, trading.account) { settings, account ->
            settings.watchlist.map { it.symbol }.toSet() + account?.positions?.map { it.symbol }.orEmpty()
        },
        onWatch = { watched ->
            trading.updateSettings { s -> if (s.watchlist.any { it.symbol == watched.symbol }) s else s.copy(watchlist = s.watchlist + watched) }
        },
    )

    /** The AI league from the feed: real trades at real prices. */
    private val ai = AiLeague(feed, ::nowMillis)

    /** Shared cross-device league on Firebase; disabled when this build has no Firebase config. */
    val online = OnlineLeague(
        // Off for tests and screenshot harnesses: they must never read or write the real league.
        config = if (!onlineLeague) null else FirebaseConfig(
            apiKey = AppConfig.FIREBASE_API_KEY,
            databaseUrl = AppConfig.FIREBASE_DATABASE_URL,
            emulatorHost = AppConfig.FIREBASE_EMULATOR_HOST.ifBlank { null },
        ).takeIf { it.isComplete },
        scope = scope,
        storedSession = { trading.firebaseSession },
        onSession = trading::saveFirebaseSession,
    )
    val leaderboard = LeaderboardRepository(ai, trading, market, online, scope)

    /** Unique handles: reserved online, never an AI's. */
    val handles: HandleRegistry = AppHandles(online, ai)

    /**
     * For the Friday-close notification: waits (up to [timeoutMillis]) until the leaderboard has
     * settled the week that just ended, then returns the result the player hasn't seen yet, or null
     * (no profile, already seen, or the rollover didn't finish in time).
     */
    suspend fun awaitUnseenWeeklyResult(timeoutMillis: Long = 120_000): LeagueResult? {
        trading.awaitLoaded()
        if (trading.session.value !is SessionState.Active) return null
        val week = LeagueCalendar.weekOf(nowMillis())
        val account = withTimeoutOrNull(timeoutMillis) {
            trading.session.mapNotNull { (it as? SessionState.Active)?.account }.first { it.leagueWeek >= week }
        }
        return account?.unseenResult
    }

    /**
     * The UI came to the foreground ([visible]) or left it. Network detection only runs in the
     * foreground (Doze makes background readings unreliable), and returning refreshes prices at once.
     */
    fun setForeground(visible: Boolean) {
        if (visible) {
            connectivity.foreground()
            market.refreshNow()
        } else {
            connectivity.background()
        }
    }

    private fun start() {
        market.start(scope)
        trading.start()
        ai.start(scope, leaderboard.myLeague)
        // Connect once saved state (including the stored Firebase identity) has loaded.
        scope.launch {
            trading.awaitLoaded()
            online.start()
        }
    }

    companion object {
        private var instance: AppGraph? = null

        private fun defaultFeedHttp() = HttpClient { install(HttpTimeout) { requestTimeoutMillis = 20_000 } }

        /**
         * Returns the singleton graph, creating it on first use with the platform's storage directory.
         * Platforms pass their [network] monitor (Wi-Fi, mobile data…); tests pass [feedHttp] to serve a
         * fake feed, which also keeps the online league off ([onlineLeague]), so fake players are
         * never published to, and real players never shown in, test runs and screenshots.
         */
        fun get(
            storageDirectory: String,
            feedHttp: HttpClient? = null,
            network: NetworkMonitor? = null,
            onlineLeague: Boolean = feedHttp == null,
        ): AppGraph =
            instance ?: AppGraph(storageDirectory, feedHttp ?: defaultFeedHttp(), network, onlineLeague).also {
                instance = it
                it.start()
            }
    }
}
