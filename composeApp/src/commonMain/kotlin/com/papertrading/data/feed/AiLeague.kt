package com.papertrading.data.feed

import com.papertrading.data.TradeEvent
import com.papertrading.domain.Account
import com.papertrading.domain.Avatar
import com.papertrading.domain.EquityPoint
import com.papertrading.domain.Position
import com.papertrading.domain.Progression
import com.papertrading.domain.RiskAppetite
import com.papertrading.domain.Tier
import com.papertrading.domain.TradeResult
import com.papertrading.domain.TradeSide
import com.papertrading.domain.TraderProfile
import com.papertrading.domain.TradingEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** An AI trader as the app sees it: a normal account (scored like any player) in a fixed league. */
data class Rival(val account: Account, val league: Tier)

/**
 * The AI league from the feed (docs/FEED.md). Every AI trade is a real trade at a real minute's
 * price, published every ~15 minutes by the feed job.
 *
 * **Trickle-in:** a window's trades are revealed over the following window,
 * `visibleAt = timestamp + (asOf - windowStart)`, so the live feed shows them one by one, in step
 * with the 15-minute-delayed prices. Accounts only include trades that are visible.
 */
class AiLeague(
    private val feed: FeedClient,
    private val clock: () -> Long,
) {
    private val files = MutableStateFlow<Map<Tier, FeedAiLeague>>(emptyMap())
    private val _rivals = MutableStateFlow<Map<Tier, List<Rival>>>(emptyMap())

    /** Every league's AI, with only the trades revealed so far. */
    val rivals: StateFlow<Map<Tier, List<Rival>>> = _rivals.asStateFlow()

    private val _events = MutableSharedFlow<TradeEvent>(extraBufferCapacity = 64)

    /** AI trades as they're revealed (all leagues; the leaderboard keeps the player's league). */
    val events: SharedFlow<TradeEvent> = _events.asSharedFlow()

    private val revealed = HashMap<String, Int>()

    fun start(scope: CoroutineScope, focus: StateFlow<Tier>) {
        // The player's league every minute; every league (all-time board, browsing) every 15 minutes.
        scope.launch {
            var lastAll = 0L
            while (true) {
                val now = clock()
                val leagues = if (now - lastAll >= ALL_LEAGUES_MILLIS) Tier.entries.toList() else listOf(focus.value)
                var allOk = true
                for (league in leagues) allOk = load(league) && allOk
                if (leagues.size > 1 && allOk) lastAll = now
                delay(POLL_MILLIS)
            }
        }
        // Reveal trades as their time comes.
        scope.launch {
            while (true) {
                reveal()
                delay(REVEAL_TICK_MILLIS)
            }
        }
        scope.launch { focus.collect { load(it) } }
    }

    /** Loads one league's file. Returns false when it couldn't be read. */
    suspend fun load(league: Tier): Boolean = try {
        val file = feed.aiLeague(league)
        files.update { it + (league to file) }
        reveal()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        false
    }

    private var lastSignature: List<Long>? = null

    /** Rebuilds accounts from visible trades and emits newly revealed trades. */
    fun reveal() {
        val now = clock()
        val current = files.value
        // Skip the rebuild (and every downstream re-rank) when no file and no visible trade changed.
        val signature = current.entries.sortedBy { it.key }.flatMap { (_, file) ->
            listOf(file.meta.asOf, file.traders.sumOf { t -> t.trades.count { visibleAt(it.timestamp, file.meta) <= now } }.toLong())
        }
        if (signature == lastSignature) return
        lastSignature = signature
        val built = HashMap<Tier, List<Rival>>()
        val newEvents = ArrayList<TradeEvent>()
        for ((league, file) in current) {
            built[league] = file.traders.map { trader ->
                val visible = trader.trades.filter { visibleAt(it.timestamp, file.meta) <= now }
                val previous = revealed[trader.id]
                if (previous != null && visible.size > previous) {
                    val rival = toRival(trader, league, visible)
                    rival.account.trades.takeLast(visible.size - previous).forEach {
                        newEvents += TradeEvent(trader.id, it, shownAt = visibleAt(it.timestamp, file.meta))
                    }
                    revealed[trader.id] = visible.size
                    rival
                } else {
                    revealed[trader.id] = visible.size
                    toRival(trader, league, visible)
                }
            }
        }
        _rivals.value = built
        newEvents.sortedBy { it.trade.timestamp }.forEach { _events.tryEmit(it) }
    }

    /** When an AI trade in [league] made at [timestamp] appeared in the app (see [visibleAt]). */
    fun shownAt(league: Tier, timestamp: Long): Long =
        files.value[league]?.meta?.let { visibleAt(timestamp, it) } ?: timestamp

    /**
     * A league's AI as they stood at [cutoff] (week settlement): every trade up to then counts.
     * Null when the league's file couldn't be loaded, which isn't the same as a league without AI.
     */
    suspend fun leagueAt(league: Tier, cutoff: Long): List<Rival>? {
        val file = files.value[league] ?: runCatching { feed.aiLeague(league) }.getOrNull() ?: return null
        return file.traders.map { trader -> toRival(trader, league, trader.trades.filter { it.timestamp <= cutoff }) }
    }

    companion object {
        const val POLL_MILLIS = 60_000L
        const val ALL_LEAGUES_MILLIS = 15 * 60_000L
        const val REVEAL_TICK_MILLIS = 2_000L

        /**
         * When a trade appears in the app (see the class doc). Only the latest [TRICKLE_WINDOW_MILLIS]
         * trickles in: a publish can span much longer (the first run's three-week backfill, or runs
         * missed overnight), and delaying all of that by the whole span would hide it for weeks.
         * Anything older is visible at once.
         */
        fun visibleAt(timestamp: Long, meta: FeedMeta): Long {
            val trickleStart = maxOf(meta.windowStart, meta.windowEnd - TRICKLE_WINDOW_MILLIS)
            return if (timestamp < trickleStart) timestamp else timestamp + (meta.asOf - trickleStart)
        }

        /** One feed window: the span whose trades are revealed over the next window. */
        const val TRICKLE_WINDOW_MILLIS = 15 * 60_000L

        /** Replays the published trades through the app's own engine, so AI books match the rules exactly. */
        fun toRival(trader: FeedAiTrader, league: Tier, trades: List<FeedAiTrade>): Rival {
            val profile = TraderProfile(
                id = trader.id,
                displayName = trader.name,
                handle = trader.handle,
                avatar = Avatar(trader.emoji, trader.shape, trader.hue),
                bio = trader.bio,
                riskAppetite = runCatching { RiskAppetite.valueOf(trader.appetite) }.getOrDefault(RiskAppetite.BALANCED),
                createdAt = trader.baseAt.takeIf { it > 0 } ?: trader.trades.firstOrNull()?.timestamp ?: 0L,
                isAi = true,
            )
            var account = Account(
                profile = profile,
                startingBalance = Progression.STARTING_BALANCE,
                cash = trader.baseCash,
                positions = trader.basePositions.map { (symbol, quantity, cost) -> Position(symbol, quantity, cost) },
                equityHistory = trader.equity
                    .filter { (t, _) -> trades.isEmpty() || t <= (trades.last().timestamp + EQUITY_GRACE_MILLIS) }
                    .map { (t, v) -> EquityPoint(t, v) },
                league = league,
            )
            val prices = HashMap<String, Double>()
            account.positions.forEach { prices[it.symbol] = it.averageCost }
            for (trade in trades) {
                prices[trade.symbol] = trade.price
                val result = TradingEngine.execute(
                    account = account,
                    symbol = trade.symbol,
                    side = if (trade.buy) TradeSide.BUY else TradeSide.SELL,
                    quantity = trade.quantity,
                    price = trade.price,
                    prices = prices,
                    timestamp = trade.timestamp,
                    id = trade.id,
                )
                if (result is TradeResult.Filled) account = result.account
            }
            return Rival(account, league)
        }

        private const val EQUITY_GRACE_MILLIS = 24 * 3_600_000L
    }
}
