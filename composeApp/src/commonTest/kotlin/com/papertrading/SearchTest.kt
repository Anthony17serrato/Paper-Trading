package com.papertrading

import com.papertrading.data.MarketStatus
import com.papertrading.data.StockCatalog
import com.papertrading.data.market.SymbolDirectory
import com.papertrading.data.market.SymbolSearch
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SearchTest {

    @Test
    fun directoryCoversTheWholeMarket() {
        assertTrue(SymbolDirectory.entries.size > 3_000)
        assertEquals("Take-Two Interactive Software Inc.", SymbolDirectory.bySymbol["TTWO"]?.name)
        assertNotNull(SymbolDirectory.bySymbol["NVDA"])
        assertNotNull(SymbolDirectory.bySymbol["BRK.B"])
    }

    @Test
    fun searchIgnoresPunctuationAndSpacing() {
        for (query in listOf("Take-two", "take two", "taketwo", "TTWO", "take-two interactive")) {
            assertEquals("TTWO", SymbolSearch.rank(query, SymbolDirectory.matches).firstOrNull()?.symbol, "query=$query")
        }
        assertEquals("NVDA", SymbolSearch.rank("nvidia", SymbolDirectory.matches).first().symbol)
        // Bigger companies win ties: "apple" → AAPL, not a small company also matching.
        assertEquals("AAPL", SymbolSearch.rank("apple", SymbolDirectory.matches).first().symbol)
    }
}
