package com.papertrading.data.market

import com.papertrading.data.MarketDataSource
import com.papertrading.data.MarketStatus
import com.papertrading.domain.Quote
import com.papertrading.domain.Sector
import com.papertrading.domain.Stock
import com.papertrading.util.nowMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.time.Instant

/**
 * Real market data from Alpaca. On start it loads ~2 months of daily closes (for the 1M chart and
 * measured volatility) and the latest session's 5-minute bars (for the 1D chart), then polls
 * snapshots every few seconds. Any US stock can be added through [search] + [track].
 */
class AlpacaMarketData(
    private val api: AlpacaApi,
    initialStocks: List<Stock>,
    private val clock: () -> Long = ::nowMillis,
    private val pollMillis: Long = 3_000,
    private val retryMillis: Long = 15_000,
) : MarketDataSource {

    private val stocks = MutableStateFlow(initialStocks.associateBy { it.symbol })
    private val pending = MutableStateFlow<Set<String>>(emptySet())
    private val _quotes = MutableStateFlow<Map<String, Quote>>(emptyMap())
    private val _status = MutableStateFlow<MarketStatus>(MarketStatus.Connecting)
    override val quotes: StateFlow<Map<String, Quote>> = _quotes.asStateFlow()
    override val status: StateFlow<MarketStatus> = _status.asStateFlow()

    private var assets: List<AlpacaAsset>? = null
    private var job: Job? = null

    override fun start(scope: CoroutineScope) {
        if (job?.isActive == true) return
        job = scope.launch { run() }
    }

    override fun stop() {
        job?.cancel()
    }

    override suspend fun search(query: String): List<SymbolMatch> {
        val tracked = stocks.value.values.map { SymbolMatch(it.symbol, it.name, tracked = true) }
        val all = assets ?: runCatching { api.assets() }.getOrNull()
            ?.filter { it.exchange in LISTED_EXCHANGES }
            ?.also { assets = it }
            .orEmpty()
        // The bundled directory answers instantly; Alpaca's asset list adds anything newer.
        val others = all.map { SymbolMatch(it.symbol, it.name, tracked = false) }
        return SymbolSearch.rank(query, tracked + SymbolDirectory.matches + others)
    }

    override fun track(symbol: String, name: String) {
        if (symbol in stocks.value) return
        val stock = SymbolDirectory.bySymbol[symbol]?.toStock() ?: Stock(symbol, name, Sector.OTHER, 0.0, DEFAULT_VOLATILITY, 0.0)
        stocks.update { it + (symbol to stock) }
        pending.update { it + symbol }
    }

    private suspend fun run() {
        // Initial load, retrying on network errors. Bad keys stop the feed until the user fixes them.
        while (true) {
            try {
                bootstrap(stocks.value.keys.toList())
                break
            } catch (e: CancellationException) {
                throw e
            } catch (e: AlpacaException) {
                _status.value = MarketStatus.Error(e.message ?: "Market data error", e.unauthorized)
                if (e.unauthorized) return
            } catch (e: Exception) {
                _status.value = MarketStatus.Error("Can't reach market data. Retrying…")
            }
            delay(retryMillis)
        }
        _status.value = MarketStatus.Live(marketOpen = isMarketOpen())
        var lastClockCheck = clock()
        var lastHistoryPoint = clock()

        while (true) {
            delay(pollMillis)
            try {
                val added = pending.value
                if (added.isNotEmpty()) {
                    pending.update { it - added }
                    bootstrap(added.toList())
                }
                val now = clock()
                val appendPoint = now - lastHistoryPoint >= HISTORY_POINT_MILLIS
                if (appendPoint) lastHistoryPoint = now
                applySnapshots(api.snapshots(stocks.value.keys.toList()), appendPoint)
                if (now - lastClockCheck >= CLOCK_CHECK_MILLIS || _status.value !is MarketStatus.Live) {
                    lastClockCheck = now
                    _status.value = MarketStatus.Live(marketOpen = isMarketOpen())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: AlpacaException) {
                _status.value = MarketStatus.Error(e.message ?: "Market data error", e.unauthorized)
                if (e.unauthorized) return
            } catch (e: Exception) {
                _status.value = MarketStatus.Error("Connection lost. Retrying…")
            }
        }
    }

    private suspend fun isMarketOpen(): Boolean = runCatching { api.clock().isOpen }.getOrDefault(true)

    private suspend fun bootstrap(symbols: List<String>) {
        if (symbols.isEmpty()) return
        val now = clock()
        val daily = api.bars(symbols, "1Day", iso(now - 60 * DAY_MILLIS))
        val intraday = api.bars(symbols, "5Min", iso(now - 5 * DAY_MILLIS))
        val snapshots = api.snapshots(symbols)
        val known = stocks.value

        val loaded = symbols.mapNotNull { symbol ->
            val stock = known[symbol] ?: return@mapNotNull null
            val dailyCloses = daily[symbol].orEmpty().map { it.c }.takeLast(DAILY_POINTS)
            val sessionBars = intraday[symbol].orEmpty().let { bars ->
                val lastDate = bars.lastOrNull()?.t?.take(10) ?: return@let emptyList()
                bars.filter { it.t.startsWith(lastDate) }
            }
            val snapshot = snapshots[symbol]
            val price = snapshot?.price ?: sessionBars.lastOrNull()?.c ?: dailyCloses.lastOrNull() ?: return@mapNotNull null
            val previousClose = snapshot?.prevDailyBar?.c ?: dailyCloses.dropLast(1).lastOrNull() ?: price
            val history = (sessionBars.map { it.c } + price).let { if (it.size < 2) listOf(previousClose, price) else it }
            val measured = volatility(dailyCloses) ?: stock.volatility
            symbol to Quote(
                stock = stock.copy(volatility = measured, basePrice = price),
                price = price,
                open = previousClose,
                history = history.takeLast(MAX_HISTORY),
                dailyCloses = dailyCloses,
                isLive = true,
            )
        }.toMap()

        // Drop symbols the feed doesn't know (e.g. delisted), so they don't linger as empty rows.
        val missing = symbols.filter { it !in loaded }
        if (missing.isNotEmpty()) stocks.update { it - missing.toSet() }
        _quotes.update { it + loaded }
    }

    private fun applySnapshots(snapshots: Map<String, AlpacaSnapshot>, appendPoint: Boolean) {
        _quotes.update { current ->
            current.mapValues { (symbol, quote) ->
                val snapshot = snapshots[symbol] ?: return@mapValues quote
                val price = snapshot.price ?: return@mapValues quote
                val previousClose = snapshot.prevDailyBar?.c ?: quote.open
                val history = if (appendPoint) (quote.history + price).takeLast(MAX_HISTORY) else quote.history.dropLast(1) + price
                quote.copy(price = price, open = previousClose, history = history)
            }
        }
    }

    companion object {
        const val DEFAULT_VOLATILITY = 0.45
        private const val DAY_MILLIS = 86_400_000L
        private const val HISTORY_POINT_MILLIS = 60_000L
        private const val CLOCK_CHECK_MILLIS = 5 * 60_000L
        private const val DAILY_POINTS = 40
        private const val MAX_HISTORY = 600
        private val LISTED_EXCHANGES = setOf("NASDAQ", "NYSE", "ARCA", "AMEX", "BATS")

        /** RFC 3339 timestamp (second precision) for Alpaca query parameters. */
        fun iso(epochMillis: Long): String = Instant.fromEpochSeconds(epochMillis / 1000).toString()

        /** Annualised volatility from daily closes; `null` with too little data. */
        fun volatility(closes: List<Double>): Double? {
            if (closes.size < 10) return null
            val returns = closes.zipWithNext { a, b -> ln(b / a) }
            val mean = returns.average()
            val variance = returns.sumOf { (it - mean) * (it - mean) } / (returns.size - 1)
            return (sqrt(variance) * sqrt(252.0)).coerceIn(0.05, 2.0)
        }
    }
}
