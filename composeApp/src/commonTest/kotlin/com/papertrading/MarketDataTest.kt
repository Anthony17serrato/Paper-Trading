package com.papertrading

import com.papertrading.data.MarketStatus
import com.papertrading.data.market.AlpacaApi
import com.papertrading.data.market.AlpacaCredentials
import com.papertrading.data.market.AlpacaMarketData
import com.papertrading.data.market.SymbolMatch
import com.papertrading.data.market.SymbolSearch
import com.papertrading.domain.Sector
import com.papertrading.domain.Stock
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MarketDataTest {

    @Test
    fun searchFindsCompaniesByNameOrTicker() {
        val candidates = listOf(
            SymbolMatch("NVDA", "NVIDIA", tracked = true),
            SymbolMatch("NVDL", "GraniteShares 2x Long NVDA Daily ETF", tracked = false),
            SymbolMatch("AAPL", "Apple", tracked = true),
            SymbolMatch("BRK.B", "Berkshire Hathaway", tracked = true),
        )
        assertEquals("NVDA", SymbolSearch.rank("nvidia", candidates).first().symbol)
        assertEquals("NVDA", SymbolSearch.rank("NVDA", candidates).first().symbol)
        assertEquals(listOf("NVDA", "NVDL"), SymbolSearch.rank("nvd", candidates).map { it.symbol })
        assertEquals("BRK.B", SymbolSearch.rank("hathaway", candidates).single().symbol)
        assertTrue(SymbolSearch.rank("zzzz", candidates).isEmpty())
    }

    @Test
    fun volatilityFromDailyCloses() {
        assertNull(AlpacaMarketData.volatility(listOf(1.0, 2.0)))
        val flat = AlpacaMarketData.volatility(List(30) { 100.0 })!!
        assertEquals(0.05, flat, 1e-9) // Clamped floor.
        val choppy = AlpacaMarketData.volatility(List(30) { if (it % 2 == 0) 100.0 else 103.0 })!!
        assertTrue(choppy > 0.3)
    }

    private fun bars(symbol: String, timeframe: String): String {
        val closes = if (timeframe == "1Day") (0 until 30).map { 100.0 + it } else listOf(130.0, 131.0, 132.0)
        val date = if (timeframe == "1Day") null else "2026-11-27"
        val items = closes.mapIndexed { i, c ->
            val t = date?.let { "${it}T15:${10 + i}:00Z" } ?: "2026-10-${(i % 28 + 1).toString().padStart(2, '0')}T05:00:00Z"
            """{"t":"$t","o":$c,"h":$c,"l":$c,"c":$c,"v":1000,"n":10,"vw":$c}"""
        }
        return """{"bars":{"$symbol":[${items.joinToString(",")}]},"next_page_token":null}"""
    }

    private fun engine(unauthorized: Boolean = false) = MockEngine { request ->
        assertEquals("key", request.headers["APCA-API-KEY-ID"])
        assertEquals("secret", request.headers["APCA-API-SECRET-KEY"])
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        if (unauthorized) return@MockEngine respond("""{"message":"forbidden"}""", HttpStatusCode.Forbidden, json)
        val path = request.url.encodedPath
        val symbols = request.url.parameters["symbols"].orEmpty().split(",")
        val body = when {
            path.endsWith("/v2/stocks/bars") -> bars(symbols.first(), request.url.parameters["timeframe"]!!)
            path.endsWith("/v2/stocks/snapshots") -> symbols.joinToString(",", "{", "}") { s ->
                """"$s":{"latestTrade":{"t":"2026-11-27T20:59:59Z","p":133.5},"prevDailyBar":{"t":"2026-11-26T05:00:00Z","o":128,"h":130,"l":127,"c":129.0,"v":1}}"""
            }
            path.endsWith("/v2/clock") -> """{"timestamp":"2026-11-27T21:00:00Z","is_open":false}"""
            path.endsWith("/v2/assets") -> """[{"symbol":"NVDA","name":"NVIDIA Corporation Common Stock","exchange":"NASDAQ","status":"active","tradable":true,"class":"us_equity"},
                {"symbol":"OTCX","name":"Some OTC Thing","exchange":"OTC","status":"active","tradable":true}]"""
            else -> error("unexpected $path")
        }
        respond(body, HttpStatusCode.OK, json)
    }

    private val nvda = Stock("NVDA", "NVIDIA", Sector.TECH, 0.0, 0.5, 0.0)

    @Test
    fun loadsLiveQuotesFromAlpaca() = runTest {
        val api = AlpacaApi(HttpClient(engine()), AlpacaCredentials("key", "secret"))
        val market = AlpacaMarketData(api, listOf(nvda), clock = { 1_795_000_000_000L }, pollMillis = 1_000)
        market.start(backgroundScope)
        val quotes = market.quotes.first { it.isNotEmpty() }
        val quote = assertNotNull(quotes["NVDA"])
        assertTrue(quote.isLive)
        assertEquals(133.5, quote.price, 1e-9)
        assertEquals(129.0, quote.open, 1e-9) // Previous close.
        assertEquals(listOf(130.0, 131.0, 132.0, 133.5), quote.history)
        assertEquals(30, quote.dailyCloses.size)
        assertTrue(quote.stock.volatility < 0.5) // Measured from the steady daily series.
        assertEquals(MarketStatus.Live(marketOpen = false), market.status.first { it is MarketStatus.Live })

        // Search covers the whole listed market, excluding OTC.
        val results = market.search("nvidia")
        assertEquals(listOf("NVDA"), results.map { it.symbol })
        market.stop()
    }

    @Test
    fun badKeysSurfaceAsInvalidCredentials() = runTest {
        val api = AlpacaApi(HttpClient(engine(unauthorized = true)), AlpacaCredentials("key", "secret"))
        val market = AlpacaMarketData(api, listOf(nvda), clock = { 1_795_000_000_000L })
        market.start(backgroundScope)
        val status = assertIs<MarketStatus.Error>(market.status.first { it is MarketStatus.Error })
        assertTrue(status.invalidCredentials)
        market.stop()
    }
}
