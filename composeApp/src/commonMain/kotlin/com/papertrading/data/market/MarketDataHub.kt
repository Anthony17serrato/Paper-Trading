package com.papertrading.data.market

import com.papertrading.data.AppSettings
import com.papertrading.data.MarketDataSource
import com.papertrading.data.MarketStatus
import com.papertrading.data.StockCatalog
import com.papertrading.data.WatchedSymbol
import com.papertrading.domain.Quote
import com.papertrading.domain.Sector
import com.papertrading.domain.Stock
import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * The app's single market: real-time Alpaca data when keys are configured, otherwise free delayed
 * prices with a simulated fallback ([offline]). Switches automatically when keys change.
 */
class MarketDataHub(
    private val offline: MarketDataSource,
    private val settings: StateFlow<AppSettings>,
    private val scope: CoroutineScope,
    private val onWatch: (WatchedSymbol) -> Unit,
    private val liveFactory: (AlpacaCredentials, List<Stock>) -> MarketDataSource = { credentials, stocks ->
        AlpacaMarketData(AlpacaApi(HttpClient(), credentials), stocks)
    },
) : MarketDataSource {

    private val active = MutableStateFlow(offline)

    override val quotes: StateFlow<Map<String, Quote>> = active
        .flatMapLatest { it.quotes }
        .stateIn(scope, SharingStarted.Eagerly, offline.quotes.value)

    override val status: StateFlow<MarketStatus> = active
        .flatMapLatest { it.status }
        .stateIn(scope, SharingStarted.Eagerly, MarketStatus.Simulated)

    override fun start(scope: CoroutineScope) {
        offline.start(scope)
        // Restore stocks the user added through search (idempotent; settings load asynchronously).
        scope.launch {
            settings.map { it.watchlist }.distinctUntilChanged().collect { watched ->
                watched.forEach { offline.track(it.symbol, it.name) }
            }
        }
        scope.launch {
            settings
                .map { s -> if (s.hasMarketDataKeys) AlpacaCredentials(s.alpacaKeyId.trim(), s.alpacaSecret.trim()) else null }
                .distinctUntilChanged()
                .collect { credentials ->
                    val previous = active.value
                    if (previous !== offline) previous.stop()
                    active.value = if (credentials == null) {
                        offline
                    } else {
                        val watched = settings.value.watchlist.map { Stock(it.symbol, it.name, Sector.OTHER, 0.0, AlpacaMarketData.DEFAULT_VOLATILITY, 0.0) }
                        liveFactory(credentials, StockCatalog.stocks + watched.filter { it.symbol !in StockCatalog.bySymbol })
                            .also { it.start(this@MarketDataHub.scope) }
                    }
                }
        }
    }

    override suspend fun search(query: String): List<SymbolMatch> =
        withContext(Dispatchers.Default) { active.value.search(query) }

    override fun track(symbol: String, name: String) {
        if (symbol in quotes.value) return
        active.value.track(symbol, name)
        onWatch(WatchedSymbol(symbol, name))
    }
}
