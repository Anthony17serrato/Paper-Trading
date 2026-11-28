package com.papertrading.data

import com.papertrading.domain.Quote
import com.papertrading.domain.Stock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.random.Random

/** Source of live quotes. Implement this against a real market-data API to go beyond simulation. */
interface MarketDataSource {
    val quotes: StateFlow<Map<String, Quote>>
    fun start(scope: CoroutineScope)
}

/**
 * Simulates prices with geometric Brownian motion plus a slowly mean-reverting *trend* per stock
 * (short-term momentum). One tick is one second of wall time, with time compressed so the market
 * feels alive. Because trends persist for a while, reading momentum is a real (but noisy) edge.
 */
class MarketSimulator(
    stocks: List<Stock>,
    seed: Long,
    private val tickMillis: Long = 1_000,
    private val windowSize: Int = HISTORY_SIZE,
) : MarketDataSource {

    private val random = Random(seed)
    private val trends = HashMap<String, Double>()
    private val _quotes = MutableStateFlow(stocks.associate { it.symbol to seedQuote(it, seed) })
    override val quotes: StateFlow<Map<String, Quote>> = _quotes.asStateFlow()

    private var job: Job? = null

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
        _quotes.value = _quotes.value.mapValues { (symbol, quote) ->
            val trend = nextTrend(trends[symbol] ?: 0.0, random).also { trends[symbol] = it }
            val next = step(quote.price, quote.stock, random, trend)
            quote.copy(price = next, history = (quote.history + next).takeLast(windowSize))
        }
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
