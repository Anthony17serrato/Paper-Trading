package com.papertrading

import com.papertrading.data.StockCatalog
import com.papertrading.domain.Account
import com.papertrading.domain.Avatar
import com.papertrading.domain.Position
import com.papertrading.domain.Progression
import com.papertrading.domain.Tier
import com.papertrading.domain.TradeRejection
import com.papertrading.domain.TradeResult
import com.papertrading.domain.TradeSide
import com.papertrading.domain.TraderProfile
import com.papertrading.domain.TradingEngine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProgressionTest {

    private val start = Progression.STARTING_BALANCE

    private fun account(tier: Tier = Tier.BRONZE, cash: Double = start, positions: List<Position> = emptyList()) = Account(
        profile = TraderProfile("u", "Test", "test", Avatar("🦊", 0, 0f), createdAt = 0),
        startingBalance = start,
        cash = cash,
        positions = positions,
        peakTier = tier,
    )

    private fun Account.buy(symbol: String, qty: Int, price: Double) = TradingEngine.execute(
        this, symbol, TradeSide.BUY, qty, price, mapOf(symbol to price), 1, "x",
        limits = Progression.limitsFor(this, StockCatalog.bySymbol.getValue(symbol)),
    )

    @Test
    fun perksGrowMonotonicallyWithTier() {
        Tier.entries.zipWithNext().forEach { (a, b) ->
            val pa = Progression.powerFor(a)
            val pb = Progression.powerFor(b)
            assertTrue(pb.leverage >= pa.leverage && pb.maxPositionFraction >= pa.maxPositionFraction && pb.maxVolatility >= pa.maxVolatility)
        }
        assertEquals(1.0, Progression.powerFor(Tier.BRONZE).leverage)
    }

    @Test
    fun volatileStocksUnlockWithRank() {
        val unlockedAtBronze = StockCatalog.stocks.count { Progression.unlockTier(it) == Tier.BRONZE }
        assertTrue(unlockedAtBronze in 5 until StockCatalog.stocks.size)
        assertTrue(StockCatalog.stocks.all { Progression.unlockTier(it) <= Tier.PLATINUM })
        // QNTM (65% vol) is locked for Bronze.
        assertEquals(TradeRejection.LOCKED_SYMBOL, (account().buy("QNTM", 1, 100.0) as TradeResult.Rejected).reason)
        assertIs<TradeResult.Filled>(account(Tier.PLATINUM).buy("QNTM", 1, 100.0))
    }

    @Test
    fun bronzeCapsPositionSizeAndHasNoLeverage() {
        // 25% of $10K = $2,500 in a single name.
        assertIs<TradeResult.Filled>(account().buy("SAGE", 25, 100.0))
        assertEquals(TradeRejection.POSITION_TOO_LARGE, (account().buy("SAGE", 26, 100.0) as TradeResult.Rejected).reason)
        assertEquals(25, Progression.maxBuyQuantity(account(), "SAGE", 100.0, mapOf("SAGE" to 100.0)))
    }

    @Test
    fun higherTiersUnlockMarginBuyingPower() {
        // Diamond: 3x leverage, 100% max position -> can buy $10K in one name, then more elsewhere.
        val first = assertIs<TradeResult.Filled>(account(Tier.DIAMOND).buy("SAGE", 100, 100.0)).account
        val second = assertIs<TradeResult.Filled>(first.buy("MINT", 100, 100.0)).account
        assertEquals(-10_000.0, second.cash, 1e-9) // Borrowed on margin.
        val prices = mapOf("SAGE" to 100.0, "MINT" to 100.0)
        assertEquals(10_000.0, Progression.buyingPower(second, prices), 1e-9)
        assertEquals(TradeRejection.INSUFFICIENT_FUNDS, (second.buy("FERN", 101, 100.0) as TradeResult.Rejected).reason)
    }

    @Test
    fun marginCallSellsLargestPositionsUntilWithinLimits() {
        // Gold (1.5x): $15K of stock on $10K equity, then prices fall 25%.
        val acct = account(Tier.GOLD, cash = -5_000.0, positions = listOf(Position("SAGE", 100, 100.0), Position("MINT", 50, 100.0)))
        val crashed = mapOf("SAGE" to 75.0, "MINT" to 75.0) // equity 6,250; exposure 11,250 > 1.5 * 6,250 * 1.15
        val (after, sold) = Progression.marginCall(acct, crashed, 2, nextId = { "mc" })!!
        assertEquals(listOf("SAGE"), sold.map { it.symbol })
        assertTrue(after.marketValue(crashed) <= after.equity(crashed) * 1.5)
        assertNull(Progression.marginCall(account(Tier.GOLD), crashed, 2) { "x" })
    }

    @Test
    fun bustAndNewRunArchiveTheCareer() {
        val broke = account(cash = 1_500.0)
        assertTrue(Progression.isBust(broke, emptyMap()))
        assertFalse(Progression.isBust(account(), emptyMap()))

        val next = Progression.newRun(broke.copy(busted = true, peakTier = Tier.SILVER), finalEquity = 1_500.0, finalRating = 320, now = 99)
        assertEquals(2, next.runNumber)
        assertEquals(start, next.cash)
        assertEquals(Tier.BRONZE, next.peakTier)
        assertFalse(next.busted)
        val archived = next.pastRuns.single()
        assertEquals(Tier.SILVER, archived.peakTier)
        assertTrue(archived.busted)
        assertEquals(-0.85, archived.totalReturn, 1e-9)
    }

    @Test
    fun promotionOnlyWhenBeatingPeak() {
        assertEquals(Tier.GOLD, Progression.promotion(account(Tier.SILVER), Tier.GOLD))
        assertNull(Progression.promotion(account(Tier.GOLD), Tier.SILVER))
    }
}
