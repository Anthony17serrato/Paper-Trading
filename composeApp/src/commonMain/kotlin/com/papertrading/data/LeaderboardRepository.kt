package com.papertrading.data

import com.papertrading.data.remote.OnlineLeague
import com.papertrading.data.remote.OnlineStatus
import com.papertrading.data.remote.RemotePlayer
import com.papertrading.data.remote.RemoteTrade
import com.papertrading.domain.Account
import com.papertrading.domain.Avatar
import com.papertrading.domain.PerformanceStats
import com.papertrading.domain.Position
import com.papertrading.domain.Quote
import com.papertrading.domain.RiskProfile
import com.papertrading.domain.RiskRewardScore
import com.papertrading.domain.ScoreEngine
import com.papertrading.domain.Tier
import com.papertrading.domain.Trade
import com.papertrading.domain.TradeSide
import com.papertrading.domain.TraderProfile
import com.papertrading.util.nowMillis
import kotlin.math.roundToLong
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

/**
 * Ranks every trader in the league by risk-adjusted rating, live: real players from the online
 * league, AI rivals trading via [RivalTradingEngine], and you, all re-scored as prices move. Also
 * builds the ranked live trade feed and publishes your own player card online.
 */
class LeaderboardRepository(
    private val rivalEngine: RivalTradingEngine,
    private val trading: TradingRepository,
    market: MarketDataSource,
    private val online: OnlineLeague,
    private val scope: CoroutineScope,
    private val clock: () -> Long = ::nowMillis,
) {
    val entries: StateFlow<List<LeaderboardEntry>> = combine(
        trading.account,
        rivalEngine.rivals.sample(LIVE_REFRESH_MILLIS).onStart { emit(rivalEngine.rivals.value) },
        market.quotes.sample(LIVE_REFRESH_MILLIS).onStart { emit(market.quotes.value) },
        online.players,
    ) { account, rivals, quotes, players -> rank(account, rivals, quotes, players) }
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
        // Real players' trades from the online league.
        scope.launch {
            online.newTrades.collect { (uid, remote) ->
                val entry = entries.value.firstOrNull { it.profile.id == uid }
                    ?: online.players.value[uid]?.let { toEntry(uid, it) }
                    ?: return@collect
                val item = FeedItem(remote.toTrade(), entry.profile, entry.rank, entry.score.tier, entry.score.rating, isCurrentUser = false)
                _feed.update { feed -> (listOf(item) + feed).sortedByDescending { it.trade.timestamp }.take(MAX_FEED_ITEMS) }
            }
        }
        startPublishing()
    }

    /**
     * Keeps this device's public card current: immediately after a trade, otherwise at most every
     * [PUBLISH_INTERVAL_MILLIS] when the score or return has moved.
     */
    private fun startPublishing() {
        if (online.status.value == OnlineStatus.Disabled) return
        scope.launch {
            var lastPublished: RemotePlayer? = null
            var lastAt = 0L
            var hadAccount = false
            combine(trading.account, entries) { account, ranked -> account to ranked.firstOrNull { it.isCurrentUser } }
                .collect { (account, me) ->
                    if (account == null) {
                        if (hadAccount) runCatching { online.remove() }
                        hadAccount = false
                        lastPublished = null
                        return@collect
                    }
                    hadAccount = true
                    me ?: return@collect
                    val card = toCard(account, me)
                    val previous = lastPublished
                    val tradesChanged = previous == null || previous.trades != card.trades || previous.runNumber != card.runNumber
                    val scoreChanged = previous == null || previous.rating != card.rating || previous.tier != card.tier ||
                        kotlin.math.abs(previous.totalReturn - card.totalReturn) > 0.001 || previous.displayName != card.displayName
                    val now = clock()
                    if (tradesChanged || (scoreChanged && now - lastAt >= PUBLISH_INTERVAL_MILLIS)) {
                        runCatching { online.publish(card.copy(updatedAt = now)) }
                            .onSuccess { lastPublished = card; lastAt = now }
                    }
                }
        }
    }

    private fun toCard(account: Account, me: LeaderboardEntry): RemotePlayer {
        val s = me.score
        return RemotePlayer(
            displayName = account.profile.displayName,
            handle = account.profile.handle,
            emoji = account.profile.avatar.emoji,
            shape = account.profile.avatar.shape,
            hue = account.profile.avatar.hue,
            bio = account.profile.bio,
            rating = s.rating,
            reward = s.reward,
            risk = s.risk,
            consistency = s.consistency,
            tier = s.tier.name,
            closedTrades = s.stats.closedTrades,
            totalTrades = s.stats.totalTrades,
            totalReturn = s.stats.totalReturn,
            maxDrawdown = s.stats.maxDrawdown,
            winRate = s.stats.winRate,
            equity = (me.equity * 100).roundToLong() / 100.0,
            startingBalance = account.startingBalance,
            runNumber = account.runNumber,
            createdAt = account.profile.createdAt,
            trades = account.trades.takeLast(OnlineLeague.MAX_PUBLISHED_TRADES).map { it.toRemote() },
        )
    }

    private fun rank(
        account: Account?,
        rivals: List<Rival>,
        quotes: Map<String, Quote>,
        players: Map<String, RemotePlayer>,
    ): List<LeaderboardEntry> {
        val prices = quotes.mapValues { it.value.price }
        val all = rivals.map { score(it.account, prices, isCurrentUser = false) } +
            players.map { (uid, player) -> toEntry(uid, player) } +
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

    /** A real player from the online league, as a leaderboard row (their card carries the score). */
    private fun toEntry(uid: String, p: RemotePlayer): LeaderboardEntry {
        val tier = runCatching { Tier.valueOf(p.tier) }.getOrDefault(Tier.forRating(p.rating))
        val trades = p.trades.map { it.toTrade() }
        val stats = PerformanceStats(
            totalReturn = p.totalReturn, maxDrawdown = p.maxDrawdown, winRate = p.winRate, profitFactor = 0.0, sqn = 0.0,
            averageExposure = 0.0, tradeVolatility = 0.0, closedTrades = p.closedTrades, totalTrades = p.totalTrades,
            averageWin = 0.0, averageLoss = 0.0, bestTrade = 0.0, worstTrade = 0.0,
        )
        return LeaderboardEntry(
            rank = 0,
            profile = TraderProfile(
                id = uid, displayName = p.displayName, handle = p.handle, avatar = Avatar(p.emoji, p.shape, p.hue),
                bio = p.bio, createdAt = p.createdAt, isAi = false,
            ),
            score = RiskRewardScore(
                rating = p.rating, reward = p.reward, risk = p.risk, consistency = p.consistency, tier = tier,
                riskProfile = RiskProfile.forRisk(p.risk), confidence = (p.closedTrades / ScoreEngine.PLACEMENT_TRADES.toDouble()).coerceAtMost(1.0),
                stats = stats,
            ),
            equity = p.equity,
            startingBalance = p.startingBalance,
            equityCurve = emptyList(),
            trades = trades,
            positions = emptyList(),
            isCurrentUser = false,
        )
    }

    companion object {
        private const val PUBLISH_INTERVAL_MILLIS = 30_000L
        private const val LIVE_REFRESH_MILLIS = 2_000L
        private const val MAX_FEED_ITEMS = 200
    }
}

private fun Trade.toRemote() = RemoteTrade(
    id = id, symbol = symbol, side = side.name, qty = quantity, price = price, ts = timestamp,
    pnl = realizedPnl, cost = costBasis, pv = portfolioValue,
)

private fun RemoteTrade.toTrade() = Trade(
    id = id, symbol = symbol, side = if (side == "SELL") TradeSide.SELL else TradeSide.BUY, quantity = qty, price = price,
    timestamp = ts, realizedPnl = pnl, costBasis = cost, portfolioValue = pv,
)
