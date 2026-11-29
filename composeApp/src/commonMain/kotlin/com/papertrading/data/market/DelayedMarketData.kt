package com.papertrading.data.market

import com.papertrading.data.MarketDataSource
import com.papertrading.data.MarketSimulator
import com.papertrading.data.MarketStatus
import com.papertrading.domain.Quote
import com.papertrading.util.nowMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The default, no-setup market: real prices delayed ~15 minutes from Stooq for every stock the
 * app shows, falling back per stock to the simulator whenever Stooq can't provide one. Prices from
 * Stooq are flagged `isDelayed`; the UI labels the market "Delayed" when any real price is in use.
 */
class DelayedMarketData(
    private val simulator: MarketSimulator,
    private val stooq: StooqApi,
    private val scope: CoroutineScope,
    private val clock: () -> Long = ::nowMillis,
    private val refreshMillis: Long = 120_000,
    private val requestSpacingMillis: Long = 250,
) : MarketDataSource {

    private val delayed = MutableStateFlow<Map<String, Quote>>(emptyMap())
    private val priority = MutableStateFlow<Set<String>>(emptySet())
    private var job: Job? = null

    override val quotes: StateFlow<Map<String, Quote>> = combine(simulator.quotes, delayed) { simulated, real ->
        simulated + real.filterKeys { it in simulated }
    }.stateIn(scope, SharingStarted.Eagerly, simulator.quotes.value)

    override val status: StateFlow<MarketStatus> = delayed
        .map { if (it.isEmpty()) MarketStatus.Simulated else MarketStatus.Delayed }
        .stateIn(scope, SharingStarted.Eagerly, MarketStatus.Simulated)

    override fun start(scope: CoroutineScope) {
        simulator.start(scope)
        if (job?.isActive == true) return
        job = scope.launch {
            var consecutiveFailures = 0
            while (true) {
                // Tracked/added stocks first, then everything else on screen.
                val symbols = (priority.value + simulator.quotes.value.keys).toList()
                priority.value = emptySet()
                for (symbol in symbols) {
                    val ok = refresh(symbol)
                    consecutiveFailures = if (ok) 0 else consecutiveFailures + 1
                    // Stooq unavailable (blocked, rate-limited, changed): stop hammering it for a while.
                    if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) break
                    if (priority.value.isNotEmpty()) break // Serve a newly added stock right away.
                    delay(requestSpacingMillis)
                }
                if (priority.value.isNotEmpty()) continue
                delay(if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) BACKOFF_MILLIS else refreshMillis)
                consecutiveFailures = 0
            }
        }
    }

    override fun stop() {
        job?.cancel()
        simulator.stop()
    }

    override suspend fun search(query: String): List<SymbolMatch> = simulator.search(query)

    override fun track(symbol: String, name: String) {
        simulator.track(symbol, name)
        priority.update { it + symbol }
    }

    /** Fetches a delayed quote (and, the first time, a month of daily closes). Returns success. */
    private suspend fun refresh(symbol: String): Boolean = try {
        val existing = delayed.value[symbol]
        val base = existing ?: simulator.quotes.value[symbol] ?: run {
            // Newly tracked stocks appear in the simulator on its next tick.
            delay(1_100)
            simulator.quotes.value[symbol]
        } ?: throw StooqException("Unknown symbol")
        val quote = stooq.quote(symbol)
        val now = clock()
        val daily = if (existing == null || existing.dailyCloses.isEmpty()) {
            stooq.dailyCloses(symbol, now - 45 * DAY_MILLIS, now)
        } else {
            null
        }
        delayed.update { map ->
            val previous = map[symbol]
            val closes = daily?.let { list -> list.filter { it.date < quote.date }.map { it.close } } ?: previous?.dailyCloses.orEmpty()
            val previousClose = closes.lastOrNull() ?: previous?.open ?: quote.open ?: quote.close
            val history = when {
                previous == null -> listOf(previousClose, quote.close)
                previous.price != quote.close -> (previous.history + quote.close).takeLast(MAX_HISTORY)
                else -> previous.history
            }
            val volatility = AlpacaMarketData.volatility(closes + quote.close) ?: base.stock.volatility
            map + (symbol to Quote(
                stock = base.stock.copy(volatility = volatility, basePrice = quote.close),
                price = quote.close,
                open = previousClose,
                history = history,
                dailyCloses = closes + quote.close,
                isLive = true,
                isDelayed = true,
            ))
        }
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    private companion object {
        const val DAY_MILLIS = 86_400_000L
        const val MAX_HISTORY = 600
        const val MAX_CONSECUTIVE_FAILURES = 5
        const val BACKOFF_MILLIS = 10 * 60_000L
    }
}
