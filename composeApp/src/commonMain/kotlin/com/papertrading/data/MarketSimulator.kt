package com.papertrading.data

import com.papertrading.data.market.SymbolDirectory
import com.papertrading.data.market.SymbolMatch
import com.papertrading.data.market.SymbolSearch
import com.papertrading.domain.Quote
import com.papertrading.domain.Stock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.random.Random

/** Where prices currently come from. */
sealed interface MarketStatus {
    /** Offline simulator (no market data connected). */
    data object Simulated : MarketStatus

    /** Free real prices, delayed ~15 minutes (no setup). */
    data object Delayed : MarketStatus
    data object Connecting : MarketStatus
    data class Live(val marketOpen: Boolean) : MarketStatus
    data class Error(val message: String, val invalidCredentials: Boolean = false) : MarketStatus
}

/** Source of quotes: the offline simulator or a real market data feed. */
interface MarketDataSource {
    val quotes: StateFlow<Map<String, Quote>>
    val status: StateFlow<MarketStatus>
    fun start(scope: CoroutineScope)
    fun stop() {}

    /** Finds tradable symbols by ticker or company name. */
    suspend fun search(query: String): List<SymbolMatch>

    /** Adds a symbol found via [search] to the streamed market. */
    fun track(symbol: String, name: String) {}
}

/**
 * Simulates prices with geometric Brownian motion plus a slowly mean-reverting *trend* per stock
 * (short-term momentum). One tick is one second of wall time, with time compressed so the market
 * feels alive. Because trends persist for a while, reading momentum is a real (but noisy) edge.
 */
class MarketSimulator(
    stocks: List<Stock>,
    private val seed: Long,
    private val tickMillis: Long = 1_000,
    private val windowSize: Int = HISTORY_SIZE,
) : MarketDataSource {

    private val random = Random(seed)
    /** Momentum state per symbol. Only touched during construction and by the ticking coroutine. */
    private val trends = HashMap<String, Double>()

    /** Stocks added via [track], seeded by the next [tick] so all state changes stay on one coroutine. */
    private val pending = MutableStateFlow<List<Stock>>(emptyList())
    private val _quotes = MutableStateFlow(stocks.associate { it.symbol to seedQuote(it, seed) })
    override val quotes: StateFlow<Map<String, Quote>> = _quotes.asStateFlow()
    override val status: StateFlow<MarketStatus> = MutableStateFlow(MarketStatus.Simulated)

    private var job: Job? = null

    override fun stop() {
        job?.cancel()
    }

    override suspend fun search(query: String): List<SymbolMatch> =
        SymbolSearch.rank(query, _quotes.value.values.map { SymbolMatch(it.symbol, it.stock.name, tracked = true) } + SymbolDirectory.matches)

    /** Adds any directory stock, simulated from its reference price. */
    override fun track(symbol: String, name: String) {
        if (symbol in _quotes.value) return
        val stock = SymbolDirectory.bySymbol[symbol]?.toStock() ?: return
        pending.update { list -> if (list.any { it.symbol == symbol }) list else list + stock }
    }

    override fun start(scope: CoroutineScope) {
        if (job?.isActive == true) return
        job = scope.launch {
            while (isActive) {
                delay(tickMillis)
                tick()
            }
        }
    }

    /** Advances every price by one step. Exposed for tests. */
    fun tick() {
        val added = pending.getAndUpdate { emptyList() }
            .filter { it.symbol !in _quotes.value }
            .associate { it.symbol to seedQuote(it, seed) }
        val current = _quotes.value
        _quotes.value = current.mapValues { (symbol, quote) ->
            val trend = nextTrend(trends[symbol] ?: 0.0, random).also { trends[symbol] = it }
            val next = step(quote.price, quote.stock, random, trend)
            quote.copy(price = next, history = (quote.history + next).takeLast(windowSize))
        } + added
    }

    private fun seedQuote(stock: Stock, seed: Long): Quote {
        // Deterministic per-symbol history so charts look the same across launches.
        val rnd = Random(seed xor stock.symbol.hashCode().toLong())
        val prices = ArrayList<Double>(windowSize)
        var price = stock.basePrice
        var trend = 0.0
        repeat(windowSize) {
            trend = nextTrend(trend, rnd)
            price = step(price, stock, rnd, trend)
            prices += price
        }
        trends[stock.symbol] = trend
        return Quote(stock = stock, price = price, open = prices.first(), history = prices)
    }

    companion object {
        const val HISTORY_SIZE = 600

        /** Fraction of a trading year that one tick represents. */
        private const val DT = 1.0 / 50_400.0

        /** Persistence of the momentum regime per tick (~50 tick half-life). */
        private const val TREND_PERSISTENCE = 0.986
        private const val TREND_NOISE = 0.012

        /** AR(1) momentum state in units of per-tick standard deviations. */
        fun nextTrend(previous: Double, random: Random): Double =
            TREND_PERSISTENCE * previous + TREND_NOISE * random.nextGaussian()

        fun step(price: Double, stock: Stock, random: Random, trend: Double = 0.0): Double {
            val z = random.nextGaussian()
            val sigma = stock.volatility
            val tickSigma = sigma * sqrt(DT)
            val next = price * exp((stock.drift - 0.5 * sigma * sigma) * DT + tickSigma * (z + trend))
            return next.coerceAtLeast(0.5)
        }
    }
}

/** Standard normal sample via Box–Muller. */
fun Random.nextGaussian(): Double {
    var u1 = nextDouble()
    while (u1 <= 1e-12) u1 = nextDouble()
    val u2 = nextDouble()
    return sqrt(-2.0 * ln(u1)) * cos(2.0 * PI * u2)
}
