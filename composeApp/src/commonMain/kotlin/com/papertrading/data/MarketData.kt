package com.papertrading.data

import com.papertrading.data.market.SymbolMatch
import com.papertrading.domain.Quote
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow

/** Where prices currently stand. Prices only ever come from the shared feed (no fallbacks). */
sealed interface MarketStatus {
    /** Nothing loaded yet. */
    data object Connecting : MarketStatus

    /** Real prices from the feed, delayed ~15 minutes. [asOf] is when the feed was published. */
    data class Delayed(val marketOpen: Boolean, val asOf: Long) : MarketStatus

    /** The feed can't be read right now; the last prices (if any) stay visible. */
    data class Error(val message: String) : MarketStatus
}

/** Source of quotes for the whole app. */
interface MarketDataSource {
    val quotes: StateFlow<Map<String, Quote>>
    val status: StateFlow<MarketStatus>
    fun start(scope: CoroutineScope)
    fun stop() {}

    /** Finds tradable symbols by ticker or company name. */
    suspend fun search(query: String): List<SymbolMatch>

    /** Adds a symbol found via [search] to the user's market (and loads its chart). */
    fun track(symbol: String, name: String) {}

    /** Loads the chart for a symbol the user is looking at. */
    fun focus(symbol: String) {}
}
