package com.papertrading.data.feed

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.first
import com.papertrading.data.Connectivity
import com.papertrading.data.MarketDataSource
import com.papertrading.data.MarketStatus
import com.papertrading.data.StockCatalog
import com.papertrading.data.WatchedSymbol
import com.papertrading.data.market.SymbolDirectory
import com.papertrading.data.market.SymbolMatch
import com.papertrading.data.market.SymbolSearch
import com.papertrading.domain.Quote
import com.papertrading.domain.Sector
import com.papertrading.domain.Stock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The app's market: real prices from the shared 15-minute feed (docs/FEED.md), nothing simulated.
 *
 * `quotes.json` is checked every minute (every 15 seconds while it can't be reached). The market
 * shown is the catalog plus every symbol the player cares about ([interest]: watchlist and
 * holdings) and the one being viewed. Charts (`bars/…`) load for those symbols and refresh when a
 * new feed is published.
 */
class FeedMarketData(
    private val feed: FeedClient,
    /** Reconnecting triggers an immediate refresh instead of waiting for the next check. */
    private val connectivity: Connectivity? = null,
    /** Symbols the player holds or watches; always priced and charted. */
    private val interest: Flow<Set<String>>,
    /** Persists a symbol the player added through search. */
    private val onWatch: (WatchedSymbol) -> Unit,
    private val pollMillis: Long = POLL_MILLIS,
    private val retryMillis: Long = RETRY_MILLIS,
) : MarketDataSource {

    private val _quotes = MutableStateFlow<Map<String, Quote>>(emptyMap())
    override val quotes: StateFlow<Map<String, Quote>> = _quotes.asStateFlow()

    private val _status = MutableStateFlow<MarketStatus>(MarketStatus.Connecting)
    override val status: StateFlow<MarketStatus> = _status.asStateFlow()

    private val wanted = MutableStateFlow(StockCatalog.stocks.map { it.symbol }.toSet())
    private val names = HashMap<String, String>()
    private val bars = MutableStateFlow<Map<String, FeedBars>>(emptyMap())
    /** Feed time each symbol's chart was loaded at, and the charts being loaded now (guarded by [barsLock]). */
    private val barsAsOf = HashMap<String, Long>()
    private val loading = HashSet<String>()
    private val barsLock = Mutex()
    private val downloads = Semaphore(BARS_PARALLEL)
    private var latest: FeedQuotes? = null
    private var job: Job? = null
    private var scope: CoroutineScope? = null
    private val wake = Channel<Unit>(Channel.CONFLATED)

    /** Checks the feed now instead of at the next poll (e.g. the app returned to the foreground). */
    fun refreshNow() {
        wake.trySend(Unit)
    }

    override fun start(scope: CoroutineScope) {
        if (job?.isActive == true) return
        this.scope = scope
        scope.launch { interest.collect { symbols -> addWanted(symbols) } }
        job = scope.launch {
            while (true) {
                val ok = refresh()
                val wait = if (ok) pollMillis else retryMillis
                // Sleep until the next check, until the connection comes back after being lost, or
                // until asked to refresh now.
                val online = connectivity?.online
                val reconnected = if (online == null) emptyFlow() else flow {
                    if (online.value) online.first { !it }
                    online.first { it }
                    emit(Unit)
                }
                withTimeoutOrNull(wait) { merge(reconnected, wake.receiveAsFlow()).first() }
            }
        }
    }

    override fun stop() {
        job?.cancel()
    }

    /** One check of the feed. Returns false when it couldn't be read. */
    private suspend fun refresh(): Boolean = try {
        val fresh = feed.quotes()
        latest = fresh
        _status.value = MarketStatus.Delayed(fresh.meta.marketOpen, fresh.meta.asOf)
        rebuild()
        // Every check, not only when the feed moves: a chart that failed to load is retried even
        // while the market is closed and the feed doesn't change.
        refreshBars(wanted.value)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        _status.value = MarketStatus.Error(if (e is FeedHttpException) "Prices are unavailable right now" else "No internet connection")
        false
    }

    /** Loads the charts of [symbols] that are missing or older than the feed, a few at a time. */
    private suspend fun refreshBars(symbols: Collection<String>) {
        val asOf = latest?.meta?.asOf ?: return
        val due = barsLock.withLock {
            symbols.filter { it !in loading && barsAsOf[it] != asOf && latest?.prices?.containsKey(it) == true }
                .also { loading += it }
        }
        if (due.isEmpty()) return
        coroutineScope {
            due.map { symbol ->
                async {
                    try {
                        downloads.withPermit {
                            val loaded = feed.bars(symbol)
                            barsLock.withLock { barsAsOf[symbol] = asOf }
                            bars.update { it + (symbol to loaded) }
                            rebuild()
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // Keep the previous chart; the next check retries.
                    } finally {
                        barsLock.withLock { loading -= symbol }
                    }
                }
            }.awaitAll()
        }
        rebuild() // Once more with everything loaded (per-symbol rebuilds may finish out of order).
    }

    private fun addWanted(symbols: Set<String>) {
        val added = symbols - wanted.value
        if (added.isEmpty()) return
        wanted.update { it + added }
        rebuild()
        scope?.launch { refreshBars(added) }
    }

    /** Recomputes the visible market from the latest feed and loaded charts. */
    private fun rebuild() {
        val prices = latest?.prices ?: return
        val charts = bars.value
        _quotes.value = wanted.value.mapNotNull { symbol ->
            val p = prices[symbol] ?: return@mapNotNull null
            val chart = charts[symbol]
            symbol to Quote(
                stock = stockFor(symbol),
                price = p.price,
                // Change is measured against the previous close, like a brokerage app.
                open = p.previousClose,
                history = (chart?.day?.map { it.second }.orEmpty() + p.price).ifEmpty { listOf(p.price) },
                dailyCloses = chart?.month?.map { it.second }.orEmpty(),
                isLive = true,
                isDelayed = true,
                chartPending = chart == null,
            )
        }.toMap()
    }

    private fun stockFor(symbol: String): Stock =
        StockCatalog.bySymbol[symbol]
            ?: SymbolDirectory.bySymbol[symbol]?.toStock()
            ?: Stock(symbol, names[symbol] ?: symbol, Sector.OTHER, 0.0, 0.4, 0.0)

    /** Price of any symbol in the feed, even ones not in the visible market (e.g. other players' holdings). */
    fun priceOf(symbol: String): Double? = latest?.prices?.get(symbol)?.price

    override suspend fun search(query: String): List<SymbolMatch> = withContext(Dispatchers.Default) {
        val listed = latest?.prices?.keys.orEmpty()
        val shown = _quotes.value.values.map { SymbolMatch(it.symbol, it.stock.name, tracked = true) }
        // Only symbols the feed actually prices are offered.
        SymbolSearch.rank(query, shown + SymbolDirectory.matches.filter { listed.isEmpty() || it.symbol in listed })
    }

    override fun track(symbol: String, name: String) {
        names[symbol] = name
        if (symbol !in wanted.value) onWatch(WatchedSymbol(symbol, name))
        addWanted(setOf(symbol))
    }

    override fun focus(symbol: String) {
        addWanted(setOf(symbol))
        // The stock on screen goes first, ahead of the rest of the catalog.
        scope?.launch { refreshBars(setOf(symbol)) }
    }

    companion object {
        const val POLL_MILLIS = 60_000L
        const val RETRY_MILLIS = 15_000L
        private const val BARS_PARALLEL = 6
    }
}
