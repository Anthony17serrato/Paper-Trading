package com.papertrading

import com.papertrading.domain.RiskProfile
import com.papertrading.domain.ScoreEngine
import com.papertrading.domain.Trade
import com.papertrading.domain.TradeSide
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ScoreEngineTest {

    /** Builds round-trip trades with the given per-trade returns and position size (fraction of equity). */
    private fun history(returns: List<Double>, sizing: Double, start: Double = 100_000.0): Pair<List<Trade>, List<Double>> {
        var equity = start
        val trades = mutableListOf<Trade>()
        val curve = mutableListOf<Double>()
        returns.forEachIndexed { i, r ->
            val cost = equity * sizing
            val qty = 100
            val price = cost / qty
            trades += Trade("b$i", "NOVA", TradeSide.BUY, qty, price, i * 2L, portfolioValue = equity)
            val pnl = cost * r
            trades += Trade("s$i", "NOVA", TradeSide.SELL, qty, price * (1 + r), i * 2L + 1, pnl, cost, equity + pnl)
            equity += pnl
            curve += equity
        }
        return trades to curve
    }

    @Test
    fun newTraderStartsAtBaselineAndIsProvisional() {
        val score = ScoreEngine.score(emptyList(), emptyList(), 100_000.0)
        assertEquals(ScoreEngine.BASELINE_RATING, score.rating)
        assertTrue(score.isProvisional)
    }

    @Test
    fun maxDrawdownIsPeakToTrough() {
        assertEquals(0.5, ScoreEngine.maxDrawdown(listOf(100.0, 200.0, 100.0, 150.0)), 1e-9)
        assertEquals(0.0, ScoreEngine.maxDrawdown(listOf(1.0, 2.0, 3.0)), 1e-9)
    }

    @Test
    fun consistentSmallWinnerOutranksRecklessGambler() {
        val steady = List(20) { if (it % 4 == 3) -0.01 else 0.02 }
        val (steadyTrades, steadyCurve) = history(steady, sizing = 0.10)
        val reckless = List(20) { if (it % 2 == 0) 0.25 else -0.22 }
        val (wildTrades, wildCurve) = history(reckless, sizing = 0.90)

        val steadyScore = ScoreEngine.score(steadyTrades, steadyCurve, 100_000.0)
        val wildScore = ScoreEngine.score(wildTrades, wildCurve, 100_000.0)

        assertTrue(steadyScore.rating > wildScore.rating, "steady=${steadyScore.rating} wild=${wildScore.rating}")
        assertTrue(steadyScore.risk < wildScore.risk)
        assertEquals(RiskProfile.CONSERVATIVE, steadyScore.riskProfile)
        assertTrue(wildScore.riskProfile >= RiskProfile.AGGRESSIVE)
        assertEquals(0.75, steadyScore.stats.winRate, 1e-9)
    }

    @Test
    fun losingTraderScoresBelowWinningTraderAtSameRisk() {
        val (winT, winC) = history(List(15) { if (it % 3 == 0) -0.02 else 0.03 }, sizing = 0.3)
        val (loseT, loseC) = history(List(15) { if (it % 3 == 0) 0.02 else -0.03 }, sizing = 0.3)
        assertTrue(ScoreEngine.score(winT, winC, 100_000.0).rating > ScoreEngine.score(loseT, loseC, 100_000.0).rating)
    }

    @Test
    fun ratingsStayInRange() {
        population().forEach { account ->
            val score = ScoreEngine.score(account.trades, account.equityHistory.map { it.equity }, account.startingBalance)
            assertTrue(score.rating in 0..1000)
            assertTrue(score.reward in 0..100 && score.risk in 0..100 && score.consistency in 0..100)
        }
    }

    @Test
    fun aiPopulationSpansRatingsAndRiskProfiles() {
        val scores = population().map { account ->
            ScoreEngine.score(account.trades, account.equityHistory.map { it.equity }, account.startingBalance)
        }
        val ratings = scores.map { it.rating }
        assertTrue(ratings.max() - ratings.min() > 300, "ratings=${ratings.sorted()}")
        assertTrue(scores.map { it.riskProfile }.toSet().size >= 3, "profiles=${scores.map { it.riskProfile }}")
    }

    /** A varied population of traders (careful to reckless, skilled to unlucky) built from random round trips. */
    private fun population(): List<com.papertrading.domain.Account> = (0 until 120).map { seed ->
        val rnd = kotlin.random.Random(seed)
        val risk = rnd.nextDouble()
        val edge = rnd.nextDouble(-0.01, 0.015)
        var cash = 10_000.0
        val trades = ArrayList<com.papertrading.domain.Trade>()
        val curve = ArrayList<com.papertrading.domain.EquityPoint>()
        repeat(5 + rnd.nextInt(40)) { i ->
            val price = 50.0 + rnd.nextDouble() * 200
            val qty = maxOf(1, (cash * (0.05 + risk * 0.6) / price).toInt())
            val exit = price * (1 + edge + rnd.nextDouble(-1.0, 1.0) * (0.01 + risk * 0.08))
            val t = i * 3_600_000L
            trades += com.papertrading.domain.Trade("b$i", "AAA", com.papertrading.domain.TradeSide.BUY, qty, price, t, portfolioValue = cash)
            trades += com.papertrading.domain.Trade("s$i", "AAA", com.papertrading.domain.TradeSide.SELL, qty, exit, t + 1_800_000,
                realizedPnl = (exit - price) * qty, costBasis = price * qty, portfolioValue = cash)
            cash += (exit - price) * qty
            curve += com.papertrading.domain.EquityPoint(t + 1_800_000, cash)
        }
        com.papertrading.domain.Account(
            profile = com.papertrading.domain.TraderProfile("p$seed", "P$seed", "p$seed", com.papertrading.domain.Avatar("🦊", 0, 0f), createdAt = 0),
            startingBalance = 10_000.0, cash = cash, trades = trades, equityHistory = curve,
        )
    }
}
