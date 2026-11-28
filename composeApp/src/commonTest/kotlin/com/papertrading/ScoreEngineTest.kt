package com.papertrading

import com.papertrading.data.CompetitorGenerator
import com.papertrading.domain.RiskProfile
import com.papertrading.domain.ScoreEngine
import com.papertrading.domain.Tier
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
        assertEquals(Tier.BRONZE, score.tier)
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
        CompetitorGenerator.generate(now = 1_800_000_000_000L).map { it.account }.forEach { account ->
            val score = ScoreEngine.score(account.trades, account.equityHistory.map { it.equity }, account.startingBalance)
            assertTrue(score.rating in 0..1000)
            assertTrue(score.reward in 0..100 && score.risk in 0..100 && score.consistency in 0..100)
        }
    }

    @Test
    fun competitorLeagueSpansSeveralTiersAndRiskProfiles() {
        val scores = CompetitorGenerator.generate(now = 1_800_000_000_000L).map { it.account }.map { account ->
            ScoreEngine.score(account.trades, account.equityHistory.map { it.equity }, account.startingBalance)
        }
        assertTrue(scores.map { it.tier }.toSet().size >= 3, "tiers=${scores.map { it.tier }}")
        assertTrue(scores.map { it.riskProfile }.toSet().size >= 3, "profiles=${scores.map { it.riskProfile }}")
    }
}
