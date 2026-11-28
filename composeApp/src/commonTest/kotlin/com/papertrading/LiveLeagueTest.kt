package com.papertrading

import com.papertrading.data.CompetitorGenerator
import com.papertrading.data.MarketSimulator
import com.papertrading.data.RivalTradingEngine
import com.papertrading.data.StockCatalog
import com.papertrading.domain.TradeSide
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
}
