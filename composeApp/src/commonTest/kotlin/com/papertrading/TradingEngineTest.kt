package com.papertrading

import com.papertrading.domain.Account
import com.papertrading.domain.Avatar
import com.papertrading.domain.TradeRejection
import com.papertrading.domain.TradeResult
import com.papertrading.domain.TradeSide
import com.papertrading.domain.TraderProfile
import com.papertrading.domain.TradingEngine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class TradingEngineTest {

    private val account = Account(
        profile = TraderProfile("u", "Test", "test", Avatar("🦊", 0, 0f), createdAt = 0),
        startingBalance = 10_000.0,
        cash = 10_000.0,
    )

    private fun Account.order(side: TradeSide, qty: Int, price: Double, symbol: String = "NOVA") =
        TradingEngine.execute(this, symbol, side, qty, price, mapOf(symbol to price), timestamp = 1, id = "x")

    @Test
    fun buyDebitsCashAndOpensPosition() {
        val filled = assertIs<TradeResult.Filled>(account.order(TradeSide.BUY, 10, 100.0))
        assertEquals(9_000.0, filled.account.cash, 1e-9)
        assertEquals(10, filled.account.position("NOVA")?.quantity)
        assertEquals(10_000.0, filled.trade.portfolioValue, 1e-9)
    }

    @Test
    fun averageCostIsVolumeWeighted() {
        val first = assertIs<TradeResult.Filled>(account.order(TradeSide.BUY, 10, 100.0)).account
        val second = assertIs<TradeResult.Filled>(first.order(TradeSide.BUY, 30, 120.0)).account
        assertEquals(115.0, second.position("NOVA")!!.averageCost, 1e-9)
    }

    @Test
    fun sellRealisesPnlAndClosesPosition() {
        val bought = assertIs<TradeResult.Filled>(account.order(TradeSide.BUY, 10, 100.0)).account
        val sold = assertIs<TradeResult.Filled>(bought.order(TradeSide.SELL, 10, 110.0))
        assertEquals(100.0, sold.trade.realizedPnl, 1e-9)
        assertEquals(0.10, sold.trade.tradeReturn!!, 1e-9)
        assertEquals(10_100.0, sold.account.cash, 1e-9)
        assertNull(sold.account.position("NOVA"))
    }

    @Test
    fun partialSellKeepsAverageCost() {
        val bought = assertIs<TradeResult.Filled>(account.order(TradeSide.BUY, 10, 100.0)).account
        val sold = assertIs<TradeResult.Filled>(bought.order(TradeSide.SELL, 4, 90.0)).account
        assertEquals(6, sold.position("NOVA")!!.quantity)
        assertEquals(100.0, sold.position("NOVA")!!.averageCost, 1e-9)
    }

    @Test
    fun rejectsInvalidOrders() {
        assertEquals(TradeRejection.INSUFFICIENT_FUNDS, (account.order(TradeSide.BUY, 101, 100.0) as TradeResult.Rejected).reason)
        assertEquals(TradeRejection.INSUFFICIENT_SHARES, (account.order(TradeSide.SELL, 1, 100.0) as TradeResult.Rejected).reason)
        assertEquals(TradeRejection.INVALID_QUANTITY, (account.order(TradeSide.BUY, 0, 100.0) as TradeResult.Rejected).reason)
        assertEquals(TradeRejection.INVALID_PRICE, (account.order(TradeSide.BUY, 1, 0.0) as TradeResult.Rejected).reason)
    }

    @Test
    fun canSpendExactlyAllCash() {
        assertIs<TradeResult.Filled>(account.order(TradeSide.BUY, 100, 100.0))
        assertEquals(100, TradingEngine.maxAffordable(10_000.0, 100.0))
    }
}
