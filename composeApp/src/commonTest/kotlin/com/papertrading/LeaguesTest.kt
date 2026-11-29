package com.papertrading

import com.papertrading.data.CompetitorGenerator
import com.papertrading.domain.Account
import com.papertrading.domain.Avatar
import com.papertrading.domain.GroupMember
import com.papertrading.domain.LeagueResult
import com.papertrading.domain.TraderProfile
import com.papertrading.domain.WeeklyResultCopy
import com.papertrading.domain.LeagueCalendar
import com.papertrading.domain.LeagueRules
import com.papertrading.domain.LeagueStandings
import com.papertrading.domain.Tier
import com.papertrading.domain.Trade
import com.papertrading.domain.TradeSide
import com.papertrading.domain.WeekOutcome
import com.papertrading.domain.WeeklyScore
import com.papertrading.domain.WeeklyScoring
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LeaguesTest {

    @Test
    fun weeksEndFridayAfterTheClose() {
        val friday = 1_795_813_200_000L // 2026-11-27 (Fri) 21:00:00 UTC
        val week = LeagueCalendar.weekOf(friday)
        assertEquals(friday, LeagueCalendar.start(week))
        assertEquals(week - 1, LeagueCalendar.weekOf(friday - 1))
        assertEquals(friday + LeagueCalendar.WEEK_MILLIS, LeagueCalendar.end(week))
    }

    @Test
    fun topFiveUpBottomFiveDown() {
        assertEquals(WeekOutcome.PROMOTED, LeagueRules.outcome(5, 30, Tier.SILVER, eligible = true))
        assertEquals(WeekOutcome.STAYED, LeagueRules.outcome(6, 30, Tier.SILVER, eligible = true))
        assertEquals(WeekOutcome.STAYED, LeagueRules.outcome(25, 30, Tier.SILVER, eligible = true))
        assertEquals(WeekOutcome.DEMOTED, LeagueRules.outcome(26, 30, Tier.SILVER, eligible = true))
        // No promotion without enough trades, none above Legend, no demotion below Bronze.
        assertEquals(WeekOutcome.STAYED, LeagueRules.outcome(1, 30, Tier.SILVER, eligible = false))
        assertEquals(WeekOutcome.STAYED, LeagueRules.outcome(1, 30, Tier.LEGEND, eligible = true))
        assertEquals(WeekOutcome.STAYED, LeagueRules.outcome(30, 30, Tier.BRONZE, eligible = false))
        assertEquals(Tier.GOLD, LeagueRules.next(Tier.SILVER, WeekOutcome.PROMOTED))
        assertEquals(Tier.BRONZE, LeagueRules.next(Tier.SILVER, WeekOutcome.DEMOTED))
    }

    private fun roundTrips(returns: List<Double>, start: Double = 10_000.0): Pair<List<Trade>, List<Double>> {
        var equity = start
        val trades = mutableListOf<Trade>()
        val curve = mutableListOf<Double>()
        returns.forEachIndexed { i, r ->
            val cost = equity * 0.2
            trades += Trade("b$i", "AAPL", TradeSide.BUY, 10, cost / 10, i * 2L, portfolioValue = equity)
            trades += Trade("s$i", "AAPL", TradeSide.SELL, 10, cost / 10 * (1 + r), i * 2L + 1, cost * r, cost, equity + cost * r)
            equity += cost * r
            curve += equity
        }
        return trades to curve
    }

    @Test
    fun weeklyScoreNeedsThreeClosedTrades() {
        val (two, twoCurve) = roundTrips(listOf(0.05, 0.04))
        assertFalse(WeeklyScoring.score(two, twoCurve, 10_000.0).eligible)
        assertEquals(0, WeeklyScoring.score(two, twoCurve, 10_000.0).points)

        val (good, goodCurve) = roundTrips(listOf(0.03, 0.02, -0.01, 0.03))
        val (bad, badCurve) = roundTrips(listOf(-0.03, -0.02, 0.01, -0.03))
        val goodScore = WeeklyScoring.score(good, goodCurve, 10_000.0)
        val badScore = WeeklyScoring.score(bad, badCurve, 10_000.0)
        assertTrue(goodScore.eligible && goodScore.points > badScore.points)
        assertTrue(goodScore.weeklyReturn > 0)
    }

    @Test
    fun standingsPutScoredPlayersFirst() {
        val ranked = LeagueStandings.rank(
            listOf(
                GroupMember("idle-but-up", WeeklyScore(0, 0.10, 1)),
                GroupMember("solid", WeeklyScore(600, 0.02, 4)),
                GroupMember("best", WeeklyScore(700, 0.01, 5)),
            ),
        )
        assertEquals(listOf("best", "solid", "idle-but-up"), ranked.map { it.second.item })
        assertEquals(listOf(1, 2, 3), ranked.map { it.first })
    }

    @Test
    fun aiFillEveryLeagueAndAreStrongerHigherUp() {
        val now = 1_796_000_000_000L
        val ai = CompetitorGenerator.generate(now)
        Tier.entries.forEach { league -> assertEquals(CompetitorGenerator.AI_PER_LEAGUE, ai.count { it.league == league }) }
        val avgSkill = { league: Tier -> ai.filter { it.league == league }.map { it.skill }.average() }
        assertTrue(avgSkill(Tier.LEGEND) > avgSkill(Tier.BRONZE) + 0.4)
        assertTrue(ai.all { it.account.profile.isAi })
    }

    @Test
    fun aiHistoryIsTheSameOnEveryDevice() {
        // Generating later only adds trades; earlier ones are identical (absolute time slots).
        val earlier = CompetitorGenerator.generateLeague(Tier.GOLD, now = 1_796_000_000_000L)
        val later = CompetitorGenerator.generateLeague(Tier.GOLD, now = 1_796_400_000_000L)
        earlier.zip(later).forEach { (a, b) ->
            assertEquals(a.account.trades, b.account.trades.take(a.account.trades.size))
            assertTrue(b.account.trades.size >= a.account.trades.size)
        }
        // Most AI are active within a typical week.
        val week = LeagueCalendar.weekOf(1_796_400_000_000L)
        val activeThisWeek = later.count { rival ->
            rival.account.trades.count { it.side == TradeSide.SELL && LeagueCalendar.weekOf(it.timestamp) == week } >= LeagueRules.MIN_WEEKLY_TRADES
        }
        assertTrue(activeThisWeek > later.size / 3, "active=$activeThisWeek")
    }

    @Test
    fun unseenResultIsTheLatestWeekNotYetShown() {
        val base = Account(TraderProfile("u", "Test", "test", Avatar("🦊", 0, 0f), createdAt = 0), 10_000.0, 10_000.0)
        assertNull(base.unseenResult, "no history, nothing to show")
        val w1 = LeagueResult(10, Tier.BRONZE, 2, 30, 700, WeekOutcome.PROMOTED, 0.04)
        val w2 = LeagueResult(11, Tier.SILVER, 15, 30, 400, WeekOutcome.STAYED)
        val account = base.copy(leagueHistory = listOf(w1, w2))
        assertEquals(w2, account.unseenResult, "the newest settled week is shown")
        assertNull(account.copy(lastSeenResultWeek = 11).unseenResult, "dismissed results stay dismissed")
        assertEquals(w2, account.copy(lastSeenResultWeek = 10).unseenResult)
    }

    @Test
    fun weeklyResultCopyMatchesTheOutcome() {
        val promoted = LeagueResult(1, Tier.SILVER, 1, 30, 820, WeekOutcome.PROMOTED)
        assertEquals("Promoted!", WeeklyResultCopy.headline(promoted))
        assertTrue("Gold League" in WeeklyResultCopy.notificationTitle(promoted))
        assertTrue("#1 of 30" in WeeklyResultCopy.summary(promoted))
        val missed = LeagueResult(1, Tier.SILVER, 30, 30, 0, WeekOutcome.STAYED)
        assertEquals("Week missed", WeeklyResultCopy.headline(missed))
        assertTrue("weren't scored" in WeeklyResultCopy.summary(missed))
    }
}
