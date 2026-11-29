package com.papertrading.data

import com.papertrading.domain.EquityPoint
import com.papertrading.domain.Quote
import com.papertrading.domain.Trade
import com.papertrading.domain.TradeResult
import com.papertrading.domain.TradeSide
import com.papertrading.domain.TradingEngine
import com.papertrading.util.nowMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.min
import kotlin.random.Random

/** A filled trade by any league member, as it happens. */
data class TradeEvent(val traderId: String, val trade: Trade)

/**
 * Makes the rival league trade live against the simulated market. Every ~0.6–2s one rival
 * (riskier traders more often) evaluates their book: they take profit or cut losses on open
 * positions according to their style, or open a new position sized by their riskiness. Skilled
 * rivals pick stocks with stronger short-term momentum, which is a genuine edge in the simulator.
 *
 * Orders go through the same [TradingEngine] as the user's, so rival trades are scored identically.
 */
class RivalTradingEngine(
    initial: List<Rival>,
    private val market: MarketDataSource,
    seed: Long,
    private val clock: () -> Long = ::nowMillis,
    private val minDelayMillis: Long = 600,
    private val maxDelayMillis: Long = 2_000,
) {
    private val random = Random(seed)
    private val _rivals = MutableStateFlow(initial)
    val rivals: StateFlow<List<Rival>> = _rivals.asStateFlow()

    private val _events = MutableSharedFlow<TradeEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<TradeEvent> = _events.asSharedFlow()

    private var job: Job? = null
    private var counter = 0L

    /** Swaps in a different set of rivals (e.g. the AI of the league the player moved to). */
    fun replaceRivals(rivals: List<Rival>) {
        _rivals.value = rivals
    }

    /** Permanently removes these AI traders from the league (see [LeaguePolicy]). */
    fun retire(ids: Set<String>) {
        if (ids.isEmpty()) return
        _rivals.update { list -> list.filterNot { it.account.profile.id in ids } }
    }

    fun start(scope: CoroutineScope) {
        if (job?.isActive == true) return
        job = scope.launch {
            while (isActive) {
                delay(minDelayMillis + random.nextLong(maxDelayMillis - minDelayMillis + 1))
                step()
            }
        }
    }

    /** Lets one rival act. Returns the resulting trade event, or `null` if they held. */
    fun step(): TradeEvent? {
        val quotes = market.quotes.value
        val list = _rivals.value
        if (quotes.isEmpty() || list.isEmpty()) return null

        // Riskier and more skilled traders are more active, so the top of the table trades often.
        val index = weightedIndex(list.map { 0.4 + it.riskiness + 0.8 * it.skill.coerceAtLeast(0.0) })
        val rival = list[index]
        val order = decide(rival, quotes) ?: return null

        val prices = quotes.mapValues { it.value.price }
        val now = clock()
        val result = TradingEngine.execute(
            account = rival.account,
            symbol = order.symbol,
            side = order.side,
            quantity = order.quantity,
            price = prices.getValue(order.symbol),
            prices = prices,
            timestamp = now,
            id = "${rival.account.profile.handle}-live-${counter++}",
        )
        if (result !is TradeResult.Filled) return null

        val account = result.account
        val point = EquityPoint(now, account.equity(prices))
        val updated = rival.copy(account = account.copy(equityHistory = (account.equityHistory + point).takeLast(MAX_EQUITY_POINTS)))
        // Update by id: the list may have shrunk if a retirement happened meanwhile.
        _rivals.update { current -> current.map { if (it.account.profile.id == updated.account.profile.id) updated else it } }

        return TradeEvent(rival.account.profile.id, result.trade).also { _events.tryEmit(it) }
    }

    internal data class Order(val symbol: String, val side: TradeSide, val quantity: Int)

    internal fun decide(rival: Rival, quotes: Map<String, Quote>): Order? {
        val account = rival.account
        val now = clock()
        val disciplined = rival.skill > 0.3

        // 1) Manage open positions: take profit, stop out, or time out.
        for (position in account.positions) {
            val quote = quotes[position.symbol] ?: continue
            val pnl = quote.price / position.averageCost - 1
            val takeProfit = 0.004 + rival.riskiness * 0.012 + rival.skill.coerceAtLeast(0.0) * 0.004
            // Skilled traders cut losers quickly; unskilled ones let them run.
            val stopLoss = if (disciplined) 0.003 + rival.riskiness * 0.004 else 0.008 + rival.riskiness * 0.02
            val openedAt = account.trades.lastOrNull { it.symbol == position.symbol && it.side == TradeSide.BUY }?.timestamp ?: now
            val timedOut = now - openedAt > MAX_HOLD_MILLIS
            if (pnl >= takeProfit || pnl <= -stopLoss || timedOut) {
                return Order(position.symbol, TradeSide.SELL, position.quantity)
            }
        }

        // 2) Maybe open a new position.
        val maxPositions = 1 + (rival.riskiness * 3).toInt()
        if (account.positions.size >= maxPositions) return null
        if (random.nextDouble() > 0.55 + rival.riskiness * 0.4) return null // Patience.

        val held = account.positions.map { it.symbol }.toSet()
        val candidates = quotes.values.filter { it.symbol !in held }.shuffled(random).take(4)
        if (candidates.isEmpty()) return null
        val pick = if (random.nextDouble() < rival.skill.coerceIn(0.0, 0.95)) {
            candidates.maxBy { momentum(it) }
        } else {
            candidates.first()
        }

        val prices = quotes.mapValues { it.value.price }
        val equity = account.equity(prices)
        val fraction = (0.05 + rival.riskiness * 0.45) * (0.6 + 0.8 * random.nextDouble())
        val budget = min(equity * fraction, account.cash * 0.98)
        val quantity = (budget / pick.price).toInt()
        return if (quantity >= 1) Order(pick.symbol, TradeSide.BUY, quantity) else null
    }

    private fun weightedIndex(weights: List<Double>): Int {
        var r = random.nextDouble() * weights.sum()
        weights.forEachIndexed { i, w ->
            r -= w
            if (r <= 0) return i
        }
        return weights.lastIndex
    }

    companion object {
        private const val MOMENTUM_WINDOW = 30
        private const val MAX_HOLD_MILLIS = 3 * 60_000L
        private const val MAX_EQUITY_POINTS = 500

        /** Recent return over the momentum window. */
        fun momentum(quote: Quote): Double {
            val history = quote.history
            if (history.size <= MOMENTUM_WINDOW) return 0.0
            return quote.price / history[history.size - 1 - MOMENTUM_WINDOW] - 1
        }
    }
}
