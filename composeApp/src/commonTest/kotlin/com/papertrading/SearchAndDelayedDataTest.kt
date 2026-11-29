package com.papertrading

import com.papertrading.data.MarketSimulator
import com.papertrading.data.MarketStatus
import com.papertrading.data.StockCatalog
import com.papertrading.data.market.DelayedMarketData
import com.papertrading.data.market.StooqApi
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

class SearchAndDelayedDataTest {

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

    @Test
    fun simulatorCanTradeAnyDirectoryStock() = runTest {
        val sim = MarketSimulator(StockCatalog.stocks, seed = 1)
        assertTrue("TTWO" !in sim.quotes.value)
        assertEquals("TTWO", sim.search("take-two").first().symbol)
        sim.track("TTWO", "Take-Two")
        sim.tick()
        val quote = assertNotNull(sim.quotes.value["TTWO"])
        assertTrue(quote.price > 0)
        assertEquals(MarketSimulator.HISTORY_SIZE, quote.history.size)
    }

    private fun stooq(fail: Boolean) = StooqApi(
        HttpClient(
            MockEngine { request ->
                if (fail) return@MockEngine respond("Exceeded the daily hits limit", HttpStatusCode.OK)
                val symbol = request.url.parameters["s"]!!
                when (request.url.encodedPath) {
                    "/q/l/" -> respond(
                        "Symbol,Date,Time,Open,High,Low,Close,Volume\n${symbol.uppercase()},2026-11-27,22:00:09,100,101,99,100.5,1000\n",
                        HttpStatusCode.OK,
                    )
                    "/q/d/l/" -> respond(
                        "Date,Open,High,Low,Close,Volume\n" +
                            (1..20).joinToString("\n") { d -> "2026-11-${d.toString().padStart(2, '0')},90,91,89,${90 + d * 0.3},10" } +
                            "\n2026-11-27,100,101,99,100.5,10\n",
                        HttpStatusCode.OK,
                    )
                    else -> error("unexpected ${request.url}")
                }
            },
        ),
    )

    @Test
    fun stooqSymbolsAndDates() {
        assertEquals("brk-b.us", StooqApi.stooqSymbol("BRK.B"))
        assertEquals("20261127", StooqApi.compactDate(1_795_780_800_000L))
    }

    @Test
    fun delayedPricesOverlayTheSimulator() = runTest {
        val sim = MarketSimulator(StockCatalog.stocks.take(2), seed = 1)
        val market = DelayedMarketData(sim, stooq(fail = false), backgroundScope, clock = { 1_795_780_800_000L }, requestSpacingMillis = 0)
        market.start(backgroundScope)
        assertEquals(MarketStatus.Delayed, market.status.first { it == MarketStatus.Delayed })
        val quote = market.quotes.first { q -> q.values.all { it.isDelayed } }.values.first()
        assertEquals(100.5, quote.price, 1e-9)
        assertEquals(96.0, quote.open, 1e-9) // Previous close (Nov 20), excluding today's bar.
        assertTrue(quote.dailyCloses.size >= 20)
        market.stop()
    }

    @Test
    fun fallsBackToSimulatedWhenStooqIsUnavailable() = runTest {
        val sim = MarketSimulator(StockCatalog.stocks.take(2), seed = 1)
        val market = DelayedMarketData(sim, stooq(fail = true), backgroundScope, requestSpacingMillis = 0)
        market.start(backgroundScope)
        testScheduler.advanceTimeBy(5_000)
        assertEquals(MarketStatus.Simulated, market.status.value)
        assertFalse(market.quotes.value.values.any { it.isDelayed })
        assertEquals(2, market.quotes.value.size)
        market.stop()
    }
}
