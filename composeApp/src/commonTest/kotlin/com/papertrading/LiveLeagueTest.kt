package com.papertrading

import com.papertrading.data.CompetitorGenerator
import com.papertrading.data.FeedItem
import com.papertrading.data.LeaderboardRepository
import com.papertrading.data.MarketSimulator
import com.papertrading.data.RivalTradingEngine
import com.papertrading.data.StockCatalog
import com.papertrading.domain.Avatar
import com.papertrading.domain.Tier
import com.papertrading.domain.Trade
import com.papertrading.domain.TradeSide
import com.papertrading.domain.TraderProfile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LiveLeagueTest {

    @Test
    fun rivalsTradeLiveWithValidBooks() {
        val market = MarketSimulator(StockCatalog.stocks, seed = 3)
        var now = 1_800_000_000_000L
        val start = CompetitorGenerator.generate(now)
        val engine = RivalTradingEngine(start, market, seed = 11, clock = { now })
        val startTrades = start.sumOf { it.account.trades.size }

        var events = 0
        repeat(3_000) {
            market.tick()
            now += 1_000
            if (engine.step() != null) events++
        }

        assertTrue(events > 200, "expected lively trading, got $events")
        val rivals = engine.rivals.value
        assertEquals(startTrades + events, rivals.sumOf { it.account.trades.size })
        rivals.forEach { rival ->
            val account = rival.account
            assertTrue(account.cash >= -1e-6, "negative cash for ${account.profile.handle}")
            assertTrue(account.positions.all { it.quantity > 0 })
            // Every share held is backed by buys minus sells.
            account.positions.forEach { p ->
                val net = account.trades.filter { it.symbol == p.symbol }
                    .sumOf { if (it.side == TradeSide.BUY) it.quantity else -it.quantity }
                assertEquals(p.quantity, net, "position mismatch for ${account.profile.handle} ${p.symbol}")
            }
        }
        assertTrue(rivals.any { r -> r.account.trades.any { it.side == TradeSide.SELL && it.id.contains("-live-") } })
    }

    @Test
    fun skilledRivalsOutperformUnskilledOnAverage() {
        val market = MarketSimulator(StockCatalog.stocks, seed = 5)
        var now = 1_800_000_000_000L
        val start = CompetitorGenerator.generate(now)
        val engine = RivalTradingEngine(start, market, seed = 9, clock = { now })
        val before = start.associate { it.account.profile.id to it.account.cash }
        repeat(20_000) {
            market.tick()
            now += 1_000
            engine.step()
        }
        val prices = market.quotes.value.mapValues { it.value.price }
        fun liveReturn(r: com.papertrading.data.Rival) = r.account.equity(prices) / before.getValue(r.account.profile.id) - 1
        val (skilled, unskilled) = engine.rivals.value.partition { it.skill > 0.3 }
        assertTrue(skilled.isNotEmpty() && unskilled.isNotEmpty())
        val skilledAvg = skilled.map(::liveReturn).average()
        val unskilledAvg = unskilled.map(::liveReturn).average()
        assertTrue(skilledAvg > unskilledAvg, "skilled=$skilledAvg unskilled=$unskilledAvg")
    }

    private fun item(trader: String, rank: Int, symbol: String, side: TradeSide, user: Boolean = false) = FeedItem(
        trade = Trade("$trader-$symbol-$side-$rank", symbol, side, 1, 10.0, 0),
        profile = TraderProfile(trader, trader, trader, Avatar("🦊", 0, 0f), createdAt = 0),
        rank = rank,
        tier = Tier.GOLD,
        rating = 600,
        isCurrentUser = user,
    )

    @Test
    fun hotSymbolsOnlyCountTopTradersAndRankByBreadth() {
        val feed = listOf(
            item("a", 1, "NOVA", TradeSide.BUY),
            item("b", 2, "NOVA", TradeSide.BUY),
            item("c", 3, "NOVA", TradeSide.SELL),
            item("a", 1, "HLX", TradeSide.BUY),
            item("a", 1, "HLX", TradeSide.BUY),
            item("a", 1, "HLX", TradeSide.SELL),
            item("z", 25, "KITE", TradeSide.BUY), // outside the top 10
            item("me", 2, "MINT", TradeSide.BUY, user = true), // the user is never "hot"
        )
        val hot = LeaderboardRepository.hotSymbols(feed, topN = 10)
        assertEquals(listOf("NOVA", "HLX"), hot.map { it.symbol })
        assertEquals(3, hot[0].traders)
        assertEquals(1.0 / 3, hot[0].bias, 1e-9)
    }
}
