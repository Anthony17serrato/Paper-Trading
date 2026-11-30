package com.papertrading

import com.papertrading.domain.LeagueSeating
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
    fun realPlayersTakeSeatsAndAiOnlyFillTheLastGroup() {
        val players = (1..3).map { LeagueSeating.Seat(joinedAt = it.toLong(), id = "u$it") }
        val small = LeagueSeating.groupFor(players, me = "u2")
        assertEquals(3, small.players.size)
        assertEquals(LeagueRules.GROUP_SIZE - 3, small.aiSeats)
        // A fourth player joins: one fewer AI seat.
        val joined = LeagueSeating.groupFor(players + LeagueSeating.Seat(10, "u4"), me = "u2")
        assertEquals(LeagueRules.GROUP_SIZE - 4, joined.aiSeats)
    }

    @Test
    fun bigLeaguesSplitTheSameWayOnEveryDevice() {
        val players = (1..45).map { LeagueSeating.Seat(joinedAt = (it / 2).toLong(), id = "u" + it.toString().padStart(2, '0')) }
        val fromEarly = LeagueSeating.groupFor(players.shuffled(kotlin.random.Random(1)), me = "u03")
        val fromLate = LeagueSeating.groupFor(players.shuffled(kotlin.random.Random(2)), me = "u44")
        // The first group is full of real players, no AI.
        assertEquals(LeagueRules.GROUP_SIZE, fromEarly.players.size)
        assertEquals(0, fromEarly.aiSeats)
        // The last group gets the rest, topped up with AI.
        assertEquals(15, fromLate.players.size)
        assertEquals(LeagueRules.GROUP_SIZE - 15, fromLate.aiSeats)
        // Every device agrees on who is where, whatever order it saw players in.
        assertEquals(fromEarly, LeagueSeating.groupFor(players, me = "u03"))
        assertTrue(fromEarly.players.none { it in fromLate.players })
    }

    @Test
    fun anEmptyLeagueIsAllAi() {
        assertEquals(LeagueRules.GROUP_SIZE, LeagueSeating.groupFor(emptyList(), me = null).aiSeats)
    }

    @Test
    fun scoreRequirementCountsHeldAndSoldPositions() {
        assertEquals("Hold or sell 3 more positions this week to score", com.papertrading.domain.WeeklyScoreCopy.sellsNeeded(0))
        assertEquals("Hold or sell 1 more position this week to score", com.papertrading.domain.WeeklyScoreCopy.sellsNeeded(2))
        assertEquals("0/3 positions to score", com.papertrading.domain.WeeklyScoreCopy.progress(0))
    }

    @Test
    fun heldPositionsCountAndMoveTheWeeklyScore() {
        val week = LeagueCalendar.weekOf(1_795_813_200_000L) - 1
        val t = LeagueCalendar.start(week) + 3_600_000
        // Four buys, nothing sold yet.
        val buys = listOf("AAA", "BBB", "CCC", "DDD").mapIndexed { i, s ->
            Trade("b$i", s, TradeSide.BUY, 10, 100.0, t + i * 60_000, portfolioValue = 10_000.0)
        }
        val account = com.papertrading.domain.Account(
            profile = com.papertrading.domain.TraderProfile("u", "U", "u", com.papertrading.domain.Avatar("🦊", 0, 0f), createdAt = 0),
            startingBalance = 10_000.0, cash = 6_000.0, trades = buys,
            positions = buys.map { com.papertrading.domain.Position(it.symbol, 10, 100.0) },
            leagueWeek = week, weekStartEquity = 10_000.0,
        )
        val now = t + 3_600_000
        val up = WeeklyScoring.forAccount(account, week, buys.associate { it.symbol to 110.0 }, now)
        val down = WeeklyScoring.forAccount(account, week, buys.associate { it.symbol to 90.0 }, now)
        assertTrue(up.eligible, "4 held positions count toward the minimum")
        assertEquals(4, up.closedTrades)
        assertTrue(up.points > down.points, "gains on held positions raise the score: up=${up.points} down=${down.points}")
        assertTrue(account.trades.none { it.side == TradeSide.SELL }, "nothing is actually sold")
    }

    @Test
    fun thisWeeksPositionsOutweighOnesCarriedFromEarlierWeeks() {
        val week = LeagueCalendar.weekOf(1_795_813_200_000L) - 1
        val start = LeagueCalendar.start(week)
        fun account(boughtAt: Long): com.papertrading.domain.Account {
            val buys = listOf("AAA", "BBB", "CCC").mapIndexed { i, s ->
                Trade("b$i", s, TradeSide.BUY, 10, 100.0, boughtAt + i * 60_000, portfolioValue = 10_000.0)
            }
            return com.papertrading.domain.Account(
                profile = com.papertrading.domain.TraderProfile("u", "U", "u", com.papertrading.domain.Avatar("🦊", 0, 0f), createdAt = 0),
                startingBalance = 10_000.0, cash = 7_000.0, trades = buys,
                positions = buys.map { com.papertrading.domain.Position(it.symbol, 10, 100.0) },
                leagueWeek = week, weekStartEquity = 10_000.0,
            )
        }
        // Same three positions, same gains (one a loser, so there's a mix): bought this week vs last week.
        val prices = mapOf("AAA" to 112.0, "BBB" to 108.0, "CCC" to 97.0)
        val now = start + 2 * 24 * 3_600_000L
        val fresh = WeeklyScoring.forAccount(account(start + 3_600_000), week, prices, now)
        val carried = WeeklyScoring.forAccount(account(start - 3 * 24 * 3_600_000L), week, prices, now)
        assertTrue(carried.eligible, "carried positions keep a player in play")
        assertEquals(3, carried.closedTrades)
        assertTrue(fresh.points > carried.points, "this week's trades count more: fresh=${fresh.points} carried=${carried.points}")
    }
}
