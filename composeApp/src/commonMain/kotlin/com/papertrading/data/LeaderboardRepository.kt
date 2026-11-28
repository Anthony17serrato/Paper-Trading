package com.papertrading.data

import com.papertrading.domain.Account
import com.papertrading.domain.Position
import com.papertrading.domain.Quote
import com.papertrading.domain.RiskRewardScore
import com.papertrading.domain.ScoreEngine
import com.papertrading.domain.Tier
import com.papertrading.domain.Trade
import com.papertrading.domain.TradeSide
import com.papertrading.domain.TraderProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LeaderboardEntry(
    val rank: Int,
    val profile: TraderProfile,
    val score: RiskRewardScore,
    val equity: Double,
    val startingBalance: Double,
    val equityCurve: List<Double>,
    val trades: List<Trade>,
    val positions: List<Position>,
    val isCurrentUser: Boolean,
) {
    val totalReturn: Double get() = score.stats.totalReturn
}

/** A trade in the live feed, stamped with the trader's league standing at the moment it filled. */
data class FeedItem(
    val trade: Trade,
    val profile: TraderProfile,
    val rank: Int,
    val tier: Tier,
    val rating: Int,
    val isCurrentUser: Boolean,
) {
    val id: String get() = trade.id
}

/** How the top of the league is positioned in one symbol, derived from recent feed activity. */
data class HotSymbol(
    val symbol: String,
    val buys: Int,
    val sells: Int,
    val traders: Int,
) {
    val trades: Int get() = buys + sells
    /** -1 (all selling) .. +1 (all buying). */
    val bias: Double get() = if (trades == 0) 0.0 else (buys - sells).toDouble() / trades
}

/**
 * Ranks every trader in the league by risk-adjusted rating, live: rivals trade continuously via
 * [RivalTradingEngine] and everyone is re-scored as prices move. Also publishes the ranked live
 * trade feed.
 */
class LeaderboardRepository(
    private val rivalEngine: RivalTradingEngine,
    trading: TradingRepository,
    market: MarketDataSource,
    scope: CoroutineScope,
) {
    val entries: StateFlow<List<LeaderboardEntry>> = combine(
        trading.account,
        rivalEngine.rivals.sample(LIVE_REFRESH_MILLIS).onStart { emit(rivalEngine.rivals.value) },
        market.quotes.sample(LIVE_REFRESH_MILLIS).onStart { emit(market.quotes.value) },
    ) { account, rivals, quotes -> rank(account, rivals, quotes) }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val _feed = MutableStateFlow<List<FeedItem>>(emptyList())

    /** Most recent trades across the league, newest first. */
    val feed: StateFlow<List<FeedItem>> = _feed.asStateFlow()

    init {
        // Enforce the AI retirement policy and keep retired AI out of the engine, feed and table.
        scope.launch {
            trading.retiredAiIds.collect { retired ->
                rivalEngine.retire(retired)
                _feed.update { feed -> feed.filterNot { it.profile.id in retired } }
            }
        }
        scope.launch {
            entries.collect { ranked -> trading.retireAi(LeaguePolicy.aiToRetire(ranked) - trading.retiredAiIds.value) }
        }
        scope.launch {
            merge(rivalEngine.events, trading.tradeEvents).collect { event ->
                val entry = entries.value.firstOrNull { it.profile.id == event.traderId } ?: return@collect
                val item = FeedItem(
                    trade = event.trade,
                    profile = entry.profile,
                    rank = entry.rank,
                    tier = entry.score.tier,
                    rating = entry.score.rating,
                    isCurrentUser = entry.isCurrentUser,
                )
                _feed.update { (listOf(item) + it).take(MAX_FEED_ITEMS) }
            }
        }
    }

    private fun rank(account: Account?, rivals: List<Rival>, quotes: Map<String, Quote>): List<LeaderboardEntry> {
        val prices = quotes.mapValues { it.value.price }
        val all = rivals.map { score(it.account, prices, isCurrentUser = false) } +
            listOfNotNull(account?.let { score(it, prices, isCurrentUser = true) })
        return all
            .sortedWith(compareByDescending<LeaderboardEntry> { it.score.rating }.thenByDescending { it.totalReturn })
            .mapIndexed { index, entry -> entry.copy(rank = index + 1) }
    }

    private fun score(account: Account, prices: Map<String, Double>, isCurrentUser: Boolean): LeaderboardEntry {
        val equity = account.equity(prices)
        val curve = account.equityHistory.map { it.equity } + equity
        return LeaderboardEntry(
            rank = 0,
            profile = account.profile,
            score = ScoreEngine.score(account.trades, curve, account.startingBalance),
            equity = equity,
            startingBalance = account.startingBalance,
            equityCurve = curve,
            trades = account.trades,
            positions = account.positions,
            isCurrentUser = isCurrentUser,
        )
    }

    companion object {
        private const val LIVE_REFRESH_MILLIS = 2_000L
        private const val MAX_FEED_ITEMS = 200

        /**
         * Symbols the top [topN] traders are most active in, among the most recent [window] feed
         * items, ordered by activity.
         */
        fun hotSymbols(feed: List<FeedItem>, topN: Int, window: Int = 80): List<HotSymbol> =
            feed.take(window)
                .filter { it.rank <= topN && !it.isCurrentUser }
                .groupBy { it.trade.symbol }
                .map { (symbol, items) ->
                    HotSymbol(
                        symbol = symbol,
                        buys = items.count { it.trade.side == TradeSide.BUY },
                        sells = items.count { it.trade.side == TradeSide.SELL },
                        traders = items.map { it.profile.id }.distinct().size,
                    )
                }
                .sortedWith(compareByDescending<HotSymbol> { it.traders }.thenByDescending { it.trades })
    }
}
