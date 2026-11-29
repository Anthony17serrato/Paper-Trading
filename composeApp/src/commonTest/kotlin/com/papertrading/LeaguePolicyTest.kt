package com.papertrading

import com.papertrading.data.LeaderboardEntry
import com.papertrading.data.LeaguePolicy
import com.papertrading.domain.Avatar
import com.papertrading.domain.PerformanceStats
import com.papertrading.domain.RiskProfile
import com.papertrading.domain.RiskRewardScore
import com.papertrading.domain.Tier
import com.papertrading.domain.TraderProfile
import com.papertrading.domain.WeeklyScore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LeaguePolicyTest {

    private fun entry(rank: Int, ai: Boolean, closedTrades: Int = 20) = LeaderboardEntry(
        rank = rank,
        profile = TraderProfile("${if (ai) "bot" else "user"}-$rank", "T$rank", "t$rank", Avatar("🦊", 0, 0f), createdAt = 0, isAi = ai),
        score = RiskRewardScore(
            rating = 1000 - rank, reward = 50, risk = 20, consistency = 50,
            riskProfile = RiskProfile.BALANCED, confidence = 1.0,
            stats = PerformanceStats(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, closedTrades, closedTrades * 2, 0.0, 0.0, 0.0, 0.0),
        ),
        league = Tier.GOLD, weekly = WeeklyScore(0, 0.0, 0),
        equity = 10_000.0, startingBalance = 10_000.0, equityCurve = emptyList(), trades = emptyList(),
        positions = emptyList(), isCurrentUser = false,
    )

    @Test
    fun noRetirementUntilEnoughPlacedHumans() {
        val league = listOf(entry(1, ai = true), entry(2, ai = false), entry(3, ai = true))
        assertTrue(LeaguePolicy.aiToRetire(league, minPlacedHumans = 2).isEmpty())
    }

    @Test
    fun retiresEveryAiRankedAboveAPlacedHuman() {
        val league = listOf(
            entry(1, ai = true), entry(2, ai = false), entry(3, ai = true),
            entry(4, ai = false), entry(5, ai = true), entry(6, ai = true),
        )
        assertEquals(setOf("bot-1", "bot-3"), LeaguePolicy.aiToRetire(league, minPlacedHumans = 2))
    }

    @Test
    fun humansInPlacementDontCount() {
        val league = listOf(
            entry(1, ai = true), entry(2, ai = false), entry(3, ai = false),
            entry(4, ai = true), entry(5, ai = false, closedTrades = 3),
        )
        // The placement human at #5 is ignored, so the AI at #4 survives.
        assertEquals(setOf("bot-1"), LeaguePolicy.aiToRetire(league, minPlacedHumans = 2))
    }
}
