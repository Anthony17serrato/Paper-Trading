package com.papertrading.domain

import kotlinx.serialization.Serializable

/**
 * League weeks end every **Friday at 21:00 UTC**, after the US market close (16:00 New York in
 * winter, an hour after it in summer). Week `n` covers `[start(n), end(n))`.
 */
object LeagueCalendar {
    const val WEEK_MILLIS = 7 * 86_400_000L

    /** 1970-01-02 (a Friday) 21:00 UTC: the first boundary. */
    private const val ANCHOR_MILLIS = 86_400_000L + 21 * 3_600_000L

    fun weekOf(epochMillis: Long): Long = (epochMillis - ANCHOR_MILLIS).floorDiv(WEEK_MILLIS)

    fun start(week: Long): Long = ANCHOR_MILLIS + week * WEEK_MILLIS

    fun end(week: Long): Long = start(week + 1)
}

enum class WeekOutcome { PROMOTED, STAYED, DEMOTED }

/** A finished league week, kept in the player's history. */
@Serializable
data class LeagueResult(
    val week: Long,
    val league: Tier,
    val rank: Int,
    val groupSize: Int,
    val weeklyScore: Int,
    val outcome: WeekOutcome,
    val weeklyReturn: Double = 0.0,
) {
    val newLeague: Tier get() = LeagueRules.next(league, outcome)
}

/** Shared wording for a finished week (notification and result screen). */
/**
 * How the weekly-score requirement is worded everywhere. Sells and open positions (valued at the
 * current price) both count; buying more of a stock you hold is still one position.
 */
object WeeklyScoreCopy {
    /** e.g. "Hold or sell 2 more positions this week to score". */
    fun sellsNeeded(closedTrades: Int): String {
        val left = (LeagueRules.MIN_WEEKLY_TRADES - closedTrades).coerceAtLeast(0)
        return "Hold or sell $left more ${if (left == 1) "position" else "positions"} this week to score"
    }

    /** e.g. "1/3 positions to score". */
    fun progress(closedTrades: Int): String = "$closedTrades/${LeagueRules.MIN_WEEKLY_TRADES} positions to score"
}

object WeeklyResultCopy {
    fun headline(result: LeagueResult): String = when (result.outcome) {
        WeekOutcome.PROMOTED -> "Promoted!"
        WeekOutcome.DEMOTED -> "Demoted"
        WeekOutcome.STAYED -> if (result.weeklyScore > 0) "You held your ground" else "Week missed"
    }

    fun notificationTitle(result: LeagueResult): String = when (result.outcome) {
        WeekOutcome.PROMOTED -> "You're moving up to the ${result.newLeague.leagueName} 🎉"
        WeekOutcome.DEMOTED -> "You dropped to the ${result.newLeague.leagueName}"
        WeekOutcome.STAYED -> "Your league week is over"
    }

    fun summary(result: LeagueResult): String =
        if (result.weeklyScore > 0) {
            "You finished #${result.rank} of ${result.groupSize} with ${result.weeklyScore} points."
        } else {
            "You didn't hold or sell ${LeagueRules.MIN_WEEKLY_TRADES} positions, so you weren't scored."
        }
}

/** Duolingo-style weekly leagues: groups of similar players, top move up, bottom move down. */
object LeagueRules {
    const val GROUP_SIZE = 30
    const val PROMOTED_PER_GROUP = 5
    const val DEMOTED_PER_GROUP = 5

    /** Closed trades in a week before the weekly score counts (and promotion is possible). */
    const val MIN_WEEKLY_TRADES = 3

    /**
     * Weight in the weekly score of positions opened before the week (held, or sold this week),
     * relative to positions opened this week. They keep a player in play (they count toward
     * [MIN_WEEKLY_TRADES] in full) but this week's trading counts more.
     */
    const val CARRIED_WEIGHT = 0.5

    fun inPromotionZone(rank: Int, league: Tier): Boolean = league.next != null && rank <= PROMOTED_PER_GROUP

    fun inDemotionZone(rank: Int, groupSize: Int, league: Tier): Boolean =
        league.previous != null && groupSize > PROMOTED_PER_GROUP + DEMOTED_PER_GROUP && rank > groupSize - DEMOTED_PER_GROUP

    fun outcome(rank: Int, groupSize: Int, league: Tier, eligible: Boolean): WeekOutcome = when {
        eligible && inPromotionZone(rank, league) -> WeekOutcome.PROMOTED
        inDemotionZone(rank, groupSize, league) -> WeekOutcome.DEMOTED
        else -> WeekOutcome.STAYED
    }

    fun next(league: Tier, outcome: WeekOutcome): Tier = when (outcome) {
        WeekOutcome.PROMOTED -> league.next ?: league
        WeekOutcome.DEMOTED -> league.previous ?: league
        WeekOutcome.STAYED -> league
    }
}

/** One player's standing for the week. */
data class WeeklyScore(
    /** 0..1000 risk-adjusted score for the week; 0 until [LeagueRules.MIN_WEEKLY_TRADES] closed trades. */
    val points: Int,
    val weeklyReturn: Double,
    val closedTrades: Int,
) {
    val eligible: Boolean get() = closedTrades >= LeagueRules.MIN_WEEKLY_TRADES
}

object WeeklyScoring {
    /**
     * Scores [trades] made in a week (sells, plus open positions marked to market by [forAccount]), with [equityCurve] sampled during the week starting from
     * [startEquity]. Uses the same risk-adjusted formula as the rating, fully weighted once the
     * week has enough closed trades.
     */
    fun score(trades: List<Trade>, equityCurve: List<Double>, startEquity: Double): WeeklyScore {
        val closed = trades.count { it.side == TradeSide.SELL }
        val end = equityCurve.lastOrNull() ?: startEquity
        val weeklyReturn = if (startEquity > 0) end / startEquity - 1 else 0.0
        if (closed < LeagueRules.MIN_WEEKLY_TRADES) return WeeklyScore(0, weeklyReturn, closed)
        val score = ScoreEngine.score(trades, equityCurve, startEquity, placementTrades = LeagueRules.MIN_WEEKLY_TRADES)
        return WeeklyScore(score.rating, weeklyReturn, closed)
    }

    /** Weekly score of an account for [week], valuing open positions at [prices]. */
    fun forAccount(account: Account, week: Long, prices: Map<String, Double>, now: Long): WeeklyScore {
        val start = LeagueCalendar.start(week)
        val end = minOf(LeagueCalendar.end(week), now + 1)
        val trades = account.trades.filter { it.timestamp in start until end }
        val startEquity = account.weekStartEquity.takeIf { it > 0 && account.leagueWeek == week }
            ?: account.equityHistory.lastOrNull { it.timestamp < start }?.equity
            ?: account.equityHistory.firstOrNull()?.equity
            ?: account.startingBalance
        val points = account.equityHistory.filter { it.timestamp in start until end }.map { it.equity }
        val current = if (now < LeagueCalendar.end(week)) listOf(account.equity(prices)) else emptyList()
        // Open positions count too, marked at [prices] (the close, when settling the week).
        val scored = ScoreEngine.withOpenPositions(trades, account.positions, prices, end - 1, account.equity(prices))
        return score(weighCarried(scored), points + current, startEquity)
    }

    /**
     * Gives closed trades (real or scored-only) of positions opened before the week
     * [LeagueRules.CARRIED_WEIGHT]: a sell of a symbol not bought earlier in the week. A position
     * added to this week counts as this week's.
     */
    fun weighCarried(weekTrades: List<Trade>): List<Trade> {
        val boughtThisWeek = HashSet<String>()
        return weekTrades.sortedBy { it.timestamp }.map { trade ->
            when {
                trade.side == TradeSide.BUY -> trade.also { boughtThisWeek += it.symbol }
                trade.symbol in boughtThisWeek -> trade
                else -> trade.copy(scoreWeight = LeagueRules.CARRIED_WEIGHT)
            }
        }
    }
}

/** A member of a weekly group, for ranking. */
data class GroupMember<T>(val item: T, val score: WeeklyScore)

object LeagueStandings {
    /** Ranks a group: eligible scores first (higher better), then weekly return. Ranks are 1-based. */
    fun <T> rank(members: List<GroupMember<T>>): List<Pair<Int, GroupMember<T>>> =
        members
            .sortedWith(
                compareByDescending<GroupMember<T>> { it.score.eligible }
                    .thenByDescending { it.score.points }
                    .thenByDescending { it.score.weeklyReturn },
            )
            .mapIndexed { i, m -> (i + 1) to m }
}

/**
 * Seating for a league-week, computed identically on every device (docs/FEED.md, "Seats"): real
 * players ordered by join time, then id, fill groups of [LeagueRules.GROUP_SIZE]. Only the last
 * group has empty seats, and AI fill those. A new real player takes the next seat, replacing an AI.
 */
object LeagueSeating {
    data class Seat(val joinedAt: Long, val id: String)

    /** The real players in [me]'s group (or the last group when browsing) and how many AI seats it has. */
    data class Group(val players: List<Seat>, val aiSeats: Int)

    fun groupFor(players: List<Seat>, me: String?): Group {
        val groups = players.sortedWith(compareBy<Seat> { it.joinedAt }.thenBy { it.id }).chunked(LeagueRules.GROUP_SIZE)
        if (groups.isEmpty()) return Group(emptyList(), LeagueRules.GROUP_SIZE)
        val mine = groups.firstOrNull { group -> group.any { it.id == me } } ?: groups.last()
        val aiSeats = if (mine === groups.last()) LeagueRules.GROUP_SIZE - mine.size else 0
        return Group(mine, aiSeats)
    }
}

