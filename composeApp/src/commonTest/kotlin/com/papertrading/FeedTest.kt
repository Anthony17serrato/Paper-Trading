package com.papertrading

import com.papertrading.data.Connectivity
import com.papertrading.data.MarketStatus
import com.papertrading.data.WatchedSymbol
import com.papertrading.data.feed.AiLeague
import com.papertrading.data.feed.FeedClient
import com.papertrading.data.feed.FeedMarketData
import com.papertrading.data.feed.FeedMeta
import com.papertrading.domain.Tier
import com.papertrading.domain.TradeSide
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class FeedTest {
    private val windowStart = 1_795_812_300_000L
    private val windowEnd = windowStart + 15 * 60_000
    private val asOf = windowEnd + 60_000
    private val meta = """"v":1,"asOf":$asOf,"windowStart":$windowStart,"windowEnd":$windowEnd,"marketOpen":true,"feed":"delayed_sip""""

    private val quotes = """{$meta,"q":{"AAPL":[230.0,228.0,229.0],"KO":[70.5,70.0,70.1],"TTWO":[210.0,205.0,206.0]}}"""
    private val bars = """{"asOf":$asOf,"day":[[$windowStart,229.0],[$windowEnd,230.0]],"month":[[1,220.0],[2,225.0]]}"""

    // One AI: an old trade (visible), and a trade inside the latest window (revealed one window later).
    private val oldTs = windowStart - 3_600_000
    private val newTs = windowStart + 5 * 60_000
    private val ai = """{$meta,"traders":[{"id":"ai-gold-00","name":"Ava Chen","handle":"avaquant","emoji":"🦊","shape":1,
        "hue":140.0,"bio":"b","appetite":"BALANCED","base":{"at":0,"cash":10000.0,"positions":[]},
        "trades":[["ai-gold-00-1",$oldTs,"AAPL","BUY",10,220.0],["ai-gold-00-2",$newTs,"AAPL","SELL",10,229.5]],
        "equity":[[$oldTs,10000.0]]}]}"""

    private fun client(online: Boolean = true) = HttpClient(MockEngine { request ->
        if (!online) throw kotlinx.io.IOException("no route to host")
        val path = request.url.encodedPath
        val body = when {
            path.endsWith("/quotes.json") -> quotes
            path.endsWith("/bars/AAPL.json") -> bars
            path.endsWith("/ai/GOLD.json") -> ai
            else -> return@MockEngine respondError(HttpStatusCode.NotFound)
        }
        respond(body, HttpStatusCode.OK, headersOf("Content-Type", "application/json"))
    })

    @Test
    fun parsesEveryFeedFile() = runTest {
        val feed = FeedClient("https://feed.test", client(), Connectivity(), clock = { asOf })
        val q = feed.quotes()
        assertEquals(230.0, q.prices.getValue("AAPL").price)
        assertEquals(228.0, q.prices.getValue("AAPL").previousClose)
        assertTrue(q.meta.marketOpen)
        assertEquals(listOf(229.0, 230.0), feed.bars("AAPL").day.map { it.second })
        val league = feed.aiLeague(Tier.GOLD)
        assertEquals("Ava Chen", league.traders.single().name)
        assertEquals(2, league.traders.single().trades.size)
        assertEquals("BRK-B", FeedClient.fileName("BRK.B"))
    }

    @Test
    fun marketShowsRealPricesWithChangeAgainstThePreviousClose() = runTest {
        val watched = mutableListOf<WatchedSymbol>()
        val market = FeedMarketData(
            FeedClient("https://feed.test", client(), Connectivity(), clock = { asOf }),
            interest = MutableStateFlow(setOf("AAPL")),
            onWatch = { watched += it },
        )
        market.start(backgroundScope)
        val quote = market.quotes.first { it["AAPL"]?.history?.size == 3 }.getValue("AAPL")
        assertEquals(230.0, quote.price)
        assertEquals(228.0, quote.open)
        assertTrue(quote.isLive && quote.isDelayed)
        assertEquals(listOf(229.0, 230.0, 230.0), quote.history) // Day bars, then the latest price.
        assertIs<MarketStatus.Delayed>(market.status.value)
        assertTrue("KO" in market.quotes.value) // The built-in catalog is always shown.
        // A stock found through search joins the market and the saved watchlist.
        market.track("TTWO", "Take-Two Interactive")
        assertEquals(listOf(WatchedSymbol("TTWO", "Take-Two Interactive")), watched)
        assertEquals(210.0, market.quotes.first { "TTWO" in it }.getValue("TTWO").price)
    }

    @Test
    fun aChartThatFailedToLoadIsRetriedWhileTheFeedIsUnchanged() = runTest {
        // Market closed: the feed never changes. The first chart download fails.
        var barRequests = 0
        val flaky = HttpClient(MockEngine { request ->
            val path = request.url.encodedPath
            val body = when {
                path.endsWith("/quotes.json") -> quotes
                path.endsWith("/bars/AAPL.json") -> if (barRequests++ == 0) return@MockEngine respondError(HttpStatusCode.ServiceUnavailable) else bars
                else -> return@MockEngine respondError(HttpStatusCode.NotFound)
            }
            respond(body, HttpStatusCode.OK, headersOf("Content-Type", "application/json"))
        })
        val market = FeedMarketData(
            FeedClient("https://feed.test", flaky, Connectivity(), clock = { asOf }),
            interest = MutableStateFlow(setOf("AAPL")),
            onWatch = {},
        )
        market.start(backgroundScope)
        assertTrue(market.quotes.first { "AAPL" in it }.getValue("AAPL").chartPending, "loading until the chart arrives")
        val loaded = market.quotes.first { it["AAPL"]?.chartPending == false }.getValue("AAPL")
        assertEquals(listOf(229.0, 230.0, 230.0), loaded.history)
        assertTrue(barRequests >= 2)
    }

    @Test
    fun networkFailureMeansOfflineButAnHttpErrorDoesNot() = runTest {
        val connectivity = Connectivity()
        val offline = FeedClient("https://feed.test", client(online = false), connectivity, clock = { asOf })
        runCatching { offline.quotes() }
        assertTrue(connectivity.online.value) // One failed request (common on mobile) isn't "offline".
        runCatching { offline.quotes() }
        assertFalse(connectivity.online.value)
        val online = FeedClient("https://feed.test", client(), connectivity, clock = { asOf })
        runCatching { online.bars("MISSING") } // 404: the server answered.
        assertTrue(connectivity.online.value)
    }

    @Test
    fun aiTradesTrickleInOverTheNextWindow() = runTest {
        var now = asOf
        val league = AiLeague(FeedClient("https://feed.test", client(), Connectivity(), clock = { now }), clock = { now })
        assertTrue(league.load(Tier.GOLD))
        // At publish time only the old trade is visible: the AI holds 10 AAPL.
        var rival = league.rivals.value.getValue(Tier.GOLD).single()
        assertEquals(1, rival.account.trades.size)
        assertEquals(10, rival.account.positions.single().quantity)
        assertTrue(rival.account.profile.isAi)

        // The window's trade appears one window after it happened, and is announced once.
        val events = mutableListOf<String>()
        val collector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { league.events.collect { events += it.trade.id } }
        val revealAt = AiLeague.visibleAt(newTs, FeedMeta(asOf, windowStart, windowEnd, true, "delayed_sip"))
        assertEquals(newTs + (asOf - windowStart), revealAt)
        now = revealAt - 1
        league.reveal()
        assertTrue(events.isEmpty())
        now = revealAt
        league.reveal()
        rival = league.rivals.value.getValue(Tier.GOLD).single()
        assertEquals(TradeSide.SELL, rival.account.trades.last().side)
        assertTrue(rival.account.positions.isEmpty())
        assertEquals(10_000.0 + 10 * (229.5 - 220.0), rival.account.cash, 1e-6)
        kotlinx.coroutines.yield()
        assertEquals(listOf("ai-gold-00-2"), events)
        collector.cancel()
    }

    @Test
    fun aLongPublishOnlyTricklesItsLastWindow() {
        // The first run publishes a three-week backfill in one go.
        val end = windowEnd
        val start = end - 21 * 24 * 3_600_000L
        val meta = FeedMeta(asOf = end + 60_000, windowStart = start, windowEnd = end, marketOpen = false, feed = "delayed_sip")
        val weekOld = end - 7 * 24 * 3_600_000L
        assertEquals(weekOld, AiLeague.visibleAt(weekOld, meta), "history is visible at once")
        val lastWindow = end - 5 * 60_000
        assertEquals(lastWindow + 16 * 60_000, AiLeague.visibleAt(lastWindow, meta), "the latest window still trickles in")
    }

    @Test
    fun anUnreadableAiLeagueIsUnknownNotEmpty() = runTest {
        // Settling against "no AI" ranked a player #1 of 1; settlement must wait instead.
        val offline = AiLeague(FeedClient("https://feed.test", client(online = false), Connectivity(), clock = { asOf }), clock = { asOf })
        assertEquals(null, offline.leagueAt(Tier.GOLD, cutoff = asOf))
        val online = AiLeague(FeedClient("https://feed.test", client(), Connectivity(), clock = { asOf }), clock = { asOf })
        assertEquals(1, online.leagueAt(Tier.GOLD, cutoff = asOf)?.size)
    }

    @Test
    fun weekSettlementSeesEveryTradeUpToTheClose() = runTest {
        val league = AiLeague(FeedClient("https://feed.test", client(), Connectivity(), clock = { asOf }), clock = { asOf })
        val atClose = league.leagueAt(Tier.GOLD, cutoff = newTs)!!.single()
        assertEquals(2, atClose.account.trades.size) // Counted even though not yet revealed in the app.
        val before = league.leagueAt(Tier.GOLD, cutoff = newTs - 1)!!.single()
        assertEquals(1, before.account.trades.size)
    }

    @Test
    fun aBriefOfflineBlipIsIgnoredAndDetectionFollowsTheForeground() = kotlinx.coroutines.test.runTest {
        var listening = false
        val network = object : com.papertrading.data.NetworkMonitor {
            override val connected = MutableStateFlow(true)
            override fun start() { listening = true }
            override fun stop() { listening = false }
        }
        val connectivity = Connectivity(network, backgroundScope)
        connectivity.foreground()
        assertTrue(listening)
        // Unvalidated for a moment (waking from Doze, switching Wi-Fi to mobile): still online.
        network.connected.value = false
        testScheduler.advanceTimeBy(Connectivity.OFFLINE_GRACE_MILLIS / 2)
        network.connected.value = true
        testScheduler.advanceTimeBy(Connectivity.OFFLINE_GRACE_MILLIS * 2)
        testScheduler.runCurrent()
        assertTrue(connectivity.online.value)
        // A real outage is reported once it lasts.
        network.connected.value = false
        testScheduler.advanceTimeBy(Connectivity.OFFLINE_GRACE_MILLIS + 1)
        testScheduler.runCurrent()
        assertFalse(connectivity.online.value)
        // Back online immediately.
        network.connected.value = true
        testScheduler.runCurrent()
        assertTrue(connectivity.online.value)
        connectivity.background()
        assertFalse(listening)
    }

    @Test
    fun thePlatformNetworkDecidesWhenAvailable() {
        val network = object : com.papertrading.data.NetworkMonitor {
            override val connected = MutableStateFlow(true)
        }
        val connectivity = Connectivity(network)
        // Failed requests don't override a working network (e.g. a slow mobile connection)…
        repeat(5) { connectivity.unreachable() }
        assertTrue(connectivity.online.value)
        // …and losing the network is reported immediately, without waiting for a request to fail.
        network.connected.value = false
        assertFalse(connectivity.online.value)
        network.connected.value = true
        assertTrue(connectivity.online.value)
    }
}
