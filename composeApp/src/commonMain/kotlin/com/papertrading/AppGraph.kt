package com.papertrading

import com.papertrading.data.CompetitorGenerator
import com.papertrading.data.LeaderboardRepository
import com.papertrading.data.MarketDataSource
import com.papertrading.data.MarketSimulator
import com.papertrading.data.RivalTradingEngine
import com.papertrading.data.StateStore
import com.papertrading.data.StockCatalog
import com.papertrading.data.TradingRepository
import com.papertrading.data.market.MarketDataHub
import com.papertrading.util.nowMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Process-wide dependency graph. Lives as long as the process so the simulated market keeps ticking
 * across configuration changes on Android.
 */
class AppGraph private constructor(storageDirectory: String) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val simulator = MarketSimulator(StockCatalog.stocks, seed = 2026L)
    val trading = TradingRepository(StateStore(storageDirectory), { market }, scope)

    /** Live market data when Alpaca keys are set in Profile, otherwise the offline simulator. */
    val market: MarketDataSource = MarketDataHub(
        simulator = simulator,
        settings = trading.settings,
        scope = scope,
        onWatch = { watched ->
            trading.updateSettings { s -> if (s.watchlist.any { it.symbol == watched.symbol }) s else s.copy(watchlist = s.watchlist + watched) }
        },
    )
    private val rivals = RivalTradingEngine(CompetitorGenerator.generate(now = nowMillis()), market, seed = nowMillis())
    val leaderboard = LeaderboardRepository(rivals, trading, market, scope)

    private fun start() {
        market.start(scope)
        trading.start()
        rivals.start(scope)
    }

    companion object {
        private var instance: AppGraph? = null

        /** Returns the singleton graph, creating it on first use with the platform's storage directory. */
        fun get(storageDirectory: String): AppGraph =
            instance ?: AppGraph(storageDirectory).also {
                instance = it
                it.start()
            }
    }
}
