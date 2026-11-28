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
 * Simulates prices with geometric Brownian motion. One tick is one second of wall time,
 * with time compressed so the market feels alive while you use the app.
 */
class MarketSimulator(
    stocks: List<Stock>,
    seed: Long,
    private val tickMillis: Long = 1_000,
    private val windowSize: Int = HISTORY_SIZE,
) : MarketDataSource {

    private val random = Random(seed)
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
        _quotes.value = _quotes.value.mapValues { (_, quote) ->
            val next = step(quote.price, quote.stock, random)
            quote.copy(price = next, history = (quote.history + next).takeLast(windowSize))
        }
    }

    private fun seedQuote(stock: Stock, seed: Long): Quote {
        // Deterministic per-symbol history so charts look the same across launches.
        val rnd = Random(seed xor stock.symbol.hashCode().toLong())
        val prices = ArrayList<Double>(windowSize)
        var price = stock.basePrice
        repeat(windowSize) {
            price = step(price, stock, rnd)
            prices += price
        }
        return Quote(stock = stock, price = price, open = prices.first(), history = prices)
    }

    companion object {
        const val HISTORY_SIZE = 600

        /** Fraction of a trading year that one tick represents. */
        private const val DT = 1.0 / 25_200.0

        fun step(price: Double, stock: Stock, random: Random): Double {
            val z = random.nextGaussian()
            val sigma = stock.volatility
            val next = price * exp((stock.drift - 0.5 * sigma * sigma) * DT + sigma * sqrt(DT) * z)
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
