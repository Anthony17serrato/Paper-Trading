package com.papertrading.data

import com.papertrading.data.remote.OnlineLeague
import com.papertrading.data.remote.OnlineStatus
import com.papertrading.data.remote.RemotePlayer
import com.papertrading.data.remote.RemoteTrade
import com.papertrading.domain.Account
import com.papertrading.domain.Avatar
import com.papertrading.domain.GroupMember
import com.papertrading.domain.LeagueCalendar
import com.papertrading.domain.LeagueResult
import com.papertrading.domain.LeagueRules
import com.papertrading.domain.LeagueStandings
import com.papertrading.domain.PerformanceStats
import com.papertrading.domain.Position
import com.papertrading.domain.Quote
import com.papertrading.domain.RiskProfile
import com.papertrading.domain.RiskRewardScore
import com.papertrading.domain.ScoreEngine
import com.papertrading.domain.Tier
import com.papertrading.domain.Trade
import com.papertrading.domain.TradeSide
import com.papertrading.domain.TraderProfile
import com.papertrading.domain.WeekOutcome
import com.papertrading.domain.WeeklyScore
import com.papertrading.domain.WeeklyScoring
import com.papertrading.util.nowMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToLong

/** A trader's row: career score (all-time board) plus league and this week's score. */
data class LeaderboardEntry(
    /** Rank on the all-time board, or within the weekly group, depending on the list it's in. */
    val rank: Int,
    val profile: TraderProfile,
    /** Career risk/reward score. */
    val score: RiskRewardScore,
    val league: Tier,
    val weekly: WeeklyScore,
    val equity: Double,
    val startingBalance: Double,
    val equityCurve: List<Double>,
    val trades: List<Trade>,
    val positions: List<Position>,
    val isCurrentUser: Boolean,
) {
    val totalReturn: Double get() = score.stats.totalReturn
}

enum class LeagueZone { PROMOTION, SAFE, DEMOTION }

/** One weekly league group, ranked by weekly score. */
data class LeagueGroup(
    val league: Tier,
    val week: Long,
    /** Ranked rows; `rank` is the position in the group. */
    val members: List<LeaderboardEntry>,
) {
    val endsAt: Long get() = LeagueCalendar.end(week)
    val size: Int get() = members.size
    val me: LeaderboardEntry? get() = members.firstOrNull { it.isCurrentUser }

    fun zone(rank: Int): LeagueZone = when {
        LeagueRules.inPromotionZone(rank, league) -> LeagueZone.PROMOTION
        LeagueRules.inDemotionZone(rank, size, league) -> LeagueZone.DEMOTION
        else -> LeagueZone.SAFE
    }
}

/** A trade in the live feed, stamped with the trader's group rank and league at the moment it filled. */
data class FeedItem(
    val trade: Trade,
    val profile: TraderProfile,
    val rank: Int,
    val tier: Tier,
    val rating: Int,
    val isCurrentUser: Boolean,
) {
    val id: String get() = trade.id
}

/**
 * The competitive layer:
 * - **Weekly leagues** ([myGroup]): you, real players in your league this week and AI filling the
 *   empty seats (groups of [LeagueRules.GROUP_SIZE]), ranked by weekly score. Every Friday after the
 *   close the final standings promote the top and demote the bottom (see [checkWeekRollover]).
 * - **All-time board** ([entries]): everyone – all leagues' AI, top real players and you – ranked by
 *   career rating.
 * - **Browsing** other leagues ([browse]).
 * - The live trade feed, and publishing your cards to the online league.
 */
class LeaderboardRepository(
    private val rivalEngine: RivalTradingEngine,
    private val trading: TradingRepository,
    private val market: MarketDataSource,
    private val online: OnlineLeague,
    private val scope: CoroutineScope,
    private val clock: () -> Long = ::nowMillis,
    /** All AI, every league (the player's league is traded live by [rivalEngine]). */
    private val allAi: List<Rival> = CompetitorGenerator.generate(now = clock()),
) {
    private val week = MutableStateFlow(LeagueCalendar.weekOf(clock()))

    /** Static AI (not trading live) scored once – their history only changes on regeneration. */
    private val staticAiEntries: Map<String, LeaderboardEntry> by lazy {
        val now = clock()
        allAi.associate { it.account.profile.id to score(it.account, emptyMap(), it.league, LeagueCalendar.weekOf(now), now, isCurrentUser = false) }
    }

    private val myLeague: StateFlow<Tier> = trading.account
        .map { it?.league ?: Tier.BRONZE }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, Tier.BRONZE)

    /** Everyone, ranked by career rating. */
    val entries: StateFlow<List<LeaderboardEntry>> = combine(
        trading.account,
        rivalEngine.rivals.sample(LIVE_REFRESH_MILLIS).onStart { emit(rivalEngine.rivals.value) },
        market.quotes.sample(LIVE_REFRESH_MILLIS).onStart { emit(market.quotes.value) },
        online.allTimePlayers,
        trading.retiredAiIds,
    ) { account, rivals, quotes, players, retired -> rankAllTime(account, rivals, quotes, players, retired) }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Your league's group this week, ranked by weekly score. */
    val myGroup: StateFlow<LeagueGroup?> = combine(
        trading.account,
        rivalEngine.rivals.sample(LIVE_REFRESH_MILLIS).onStart { emit(rivalEngine.rivals.value) },
        market.quotes.sample(LIVE_REFRESH_MILLIS).onStart { emit(market.quotes.value) },
        online.leaguePlayers,
        week,
    ) { account, rivals, quotes, players, currentWeek ->
        account?.let { buildGroup(it, rivals, quotes, players, currentWeek, it.league) }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.Eagerly, null)

    private val _feed = MutableStateFlow<List<FeedItem>>(emptyList())

    /** Most recent trades in your league, newest first. */
    val feed: StateFlow<List<FeedItem>> = _feed.asStateFlow()

    init {
        // The AI of the player's league trade live; swap them when the league changes.
        scope.launch {
            myLeague.collect { league ->
                rivalEngine.replaceRivals(allAi.filter { it.league == league && it.account.profile.id !in trading.retiredAiIds.value })
                _feed.value = emptyList()
            }
        }
        // Keep retired AI out of the engine and the feed.
        scope.launch {
            trading.retiredAiIds.collect { retired ->
                rivalEngine.retire(retired)
                _feed.update { feed -> feed.filterNot { it.profile.id in retired } }
            }
        }
        scope.launch {
            entries.collect { ranked -> trading.retireAi(LeaguePolicy.aiToRetire(ranked) - trading.retiredAiIds.value) }
        }
        // Stream this league-week from the online league.
        scope.launch {
            combine(myLeague, week) { league, w -> w to league }.collect { (w, league) -> online.watchLeague(w, league.name) }
        }
        // Week clock: detect Friday's close and roll the league over.
        scope.launch {
            trading.awaitLoaded()
            while (true) {
                week.value = LeagueCalendar.weekOf(clock())
                checkWeekRollover()
                delay(WEEK_CHECK_MILLIS)
            }
        }
        scope.launch {
            merge(rivalEngine.events, trading.tradeEvents).collect { event ->
                val group = myGroup.value
                val entry = group?.members?.firstOrNull { it.profile.id == event.traderId }
                    ?: entries.value.firstOrNull { it.profile.id == event.traderId }
                    ?: return@collect
                val item = FeedItem(event.trade, entry.profile, entry.rank, entry.league, entry.score.rating, entry.isCurrentUser)
                _feed.update { (listOf(item) + it).take(MAX_FEED_ITEMS) }
            }
        }
        // Real players' trades in this league.
        scope.launch {
            online.newTrades.collect { (uid, remote) ->
                val entry = myGroup.value?.members?.firstOrNull { it.profile.id == uid }
                    ?: online.leaguePlayers.value[uid]?.let { toEntry(uid, it) }
                    ?: return@collect
                val item = FeedItem(remote.toTrade(), entry.profile, entry.rank, entry.league, entry.score.rating, isCurrentUser = false)
                _feed.update { feed -> (listOf(item) + feed).sortedByDescending { it.trade.timestamp }.take(MAX_FEED_ITEMS) }
            }
        }
        startPublishing()
    }

    /** A snapshot of any league's group this week (for browsing), refreshed while collected. */
    fun browse(league: Tier): Flow<LeagueGroup> = flow {
        while (true) {
            val currentWeek = week.value
            val account = trading.account.value
            if (account != null && account.league == league) {
                myGroup.value?.let { emit(it) }
            } else {
                val players = online.fetchLeague(currentWeek, league.name)
                val ai = allAi.filter { it.league == league }
                emit(buildGroup(null, ai, market.quotes.value, players, currentWeek, league))
            }
            delay(BROWSE_REFRESH_MILLIS)
        }
    }.flowOn(Dispatchers.Default)

    /**
     * When the week has turned (Friday 21:00 UTC), settle every week the player hasn't been settled
     * for: the first from the group's final standings, any further missed weeks as inactive.
     */
    private suspend fun checkWeekRollover() {
        val account = trading.account.value ?: return
        val now = clock()
        val currentWeek = LeagueCalendar.weekOf(now)
        val prices = market.quotes.value.mapValues { it.value.price }
        if (account.leagueWeek >= currentWeek) return
        if (account.leagueWeek < 0) {
            // First placement (new profile or data from before leagues existed).
            trading.completeWeeks(emptyList(), currentWeek, account.equity(prices))
            return
        }

        val results = mutableListOf<LeagueResult>()
        var league = account.league
        var settleWeek = account.leagueWeek
        // The week the player was active in: final standings at the close.
        val weekEnd = LeagueCalendar.end(settleWeek)
        val ai = CompetitorGenerator.generateLeague(league, now = weekEnd)
            .filter { it.account.profile.id !in trading.retiredAiIds.value }
        val humans = online.fetchLeague(settleWeek, league.name)
        val final = buildGroup(account, ai, market.quotes.value, humans, settleWeek, league, now = weekEnd)
        final.me?.let { me ->
            val outcome = LeagueRules.outcome(me.rank, final.size, league, me.weekly.eligible)
            results += LeagueResult(settleWeek, league, me.rank, final.size, me.weekly.points, outcome, me.weekly.weeklyReturn)
            league = LeagueRules.next(league, outcome)
        }
        // Weeks missed entirely: inactive, so last in the group.
        settleWeek++
        while (settleWeek < currentWeek && results.size < MAX_SETTLED_WEEKS) {
            val size = LeagueRules.GROUP_SIZE
            val outcome = LeagueRules.outcome(size, size, league, eligible = false)
            results += LeagueResult(settleWeek, league, size, size, 0, outcome)
            league = LeagueRules.next(league, outcome)
            settleWeek++
        }
        trading.completeWeeks(results, currentWeek, account.equity(prices))
    }

    /**
     * Builds a weekly group: [account] (if any), real players in the league (up to the group size,
     * split by join order when the league is big) and AI filling the remaining seats.
     */
    private fun buildGroup(
        account: Account?,
        rivals: List<Rival>,
        quotes: Map<String, Quote>,
        players: Map<String, RemotePlayer>,
        currentWeek: Long,
        league: Tier,
        now: Long = clock(),
    ): LeagueGroup {
        val prices = quotes.mapValues { it.value.price }
        val me = account?.let { score(it, prices, league, currentWeek, now, isCurrentUser = true) }
        val humans = players
            .filter { (_, p) -> p.week == currentWeek && p.tier == league.name }
            .entries.sortedBy { it.value.joinedAt }
            .map { (uid, p) -> toEntry(uid, p) }
        // Large leagues split into groups by join order; you're in the group containing your seat.
        val seats = LeagueRules.GROUP_SIZE - (if (me != null) 1 else 0)
        val myGroupHumans = if (humans.size <= seats) humans else humans.chunked(seats).last()
        val aiSeats = (seats - myGroupHumans.size).coerceAtLeast(0)
        val retired = trading.retiredAiIds.value
        val ai = rivals
            .filter { it.league == league && it.account.profile.id !in retired }
            .take(aiSeats)
            .map { score(it.account, prices, league, currentWeek, now, isCurrentUser = false) }
        val members = listOfNotNull(me) + myGroupHumans + ai
        val ranked = LeagueStandings.rank(members.map { GroupMember(it, it.weekly) })
            .map { (rank, member) -> member.item.copy(rank = rank) }
        return LeagueGroup(league, currentWeek, ranked)
    }

    private fun rankAllTime(
        account: Account?,
        rivals: List<Rival>,
        quotes: Map<String, Quote>,
        players: Map<String, RemotePlayer>,
        retired: Set<String>,
    ): List<LeaderboardEntry> {
        val prices = quotes.mapValues { it.value.price }
        val now = clock()
        val currentWeek = LeagueCalendar.weekOf(now)
        val live = rivals.associate { it.account.profile.id to score(it.account, prices, it.league, currentWeek, now, isCurrentUser = false) }
        val ai = staticAiEntries.mapValues { (id, entry) -> live[id] ?: entry }.filterKeys { it !in retired }.values
        val all = ai + players.map { (uid, p) -> toEntry(uid, p) } +
            listOfNotNull(account?.let { score(it, prices, it.league, currentWeek, now, isCurrentUser = true) })
        return all
            .sortedWith(compareByDescending<LeaderboardEntry> { it.score.rating }.thenByDescending { it.totalReturn })
            .mapIndexed { index, entry -> entry.copy(rank = index + 1) }
    }

    private fun score(
        account: Account,
        prices: Map<String, Double>,
        league: Tier,
        week: Long,
        now: Long,
        isCurrentUser: Boolean,
    ): LeaderboardEntry {
        val equity = account.equity(prices)
        val curve = account.equityHistory.map { it.equity } + equity
        return LeaderboardEntry(
            rank = 0,
            profile = account.profile,
            score = ScoreEngine.score(account.trades, curve, account.startingBalance),
            league = league,
            weekly = WeeklyScoring.forAccount(account, week, prices, now),
            equity = equity,
            startingBalance = account.startingBalance,
            equityCurve = curve,
            trades = account.trades,
            positions = account.positions,
            isCurrentUser = isCurrentUser,
        )
    }

    /**
     * Keeps this device's public cards current: immediately after a trade, otherwise at most every
     * [PUBLISH_INTERVAL_MILLIS] when a score or return has moved.
     */
    private fun startPublishing() {
        if (online.status.value == OnlineStatus.Disabled) return
        scope.launch {
            var lastPublished: RemotePlayer? = null
            var lastAt = 0L
            var published: Pair<Long, String>? = null
            combine(trading.account, myGroup) { account, group -> account to group?.me }
                .collect { (account, me) ->
                    if (account == null) {
                        published?.let { (w, league) -> runCatching { online.remove(w, league) } }
                        published = null
                        lastPublished = null
                        return@collect
                    }
                    me ?: return@collect
                    val card = toCard(account, me)
                    val previous = lastPublished
                    val changedNow = previous == null || previous.trades != card.trades || previous.runNumber != card.runNumber ||
                        previous.tier != card.tier || previous.week != card.week
                    val drifted = previous == null || previous.rating != card.rating || previous.weeklyScore != card.weeklyScore ||
                        abs(previous.totalReturn - card.totalReturn) > 0.001 || abs(previous.weeklyReturn - card.weeklyReturn) > 0.001 ||
                        previous.displayName != card.displayName
                    val now = clock()
                    if (changedNow || (drifted && now - lastAt >= PUBLISH_INTERVAL_MILLIS)) {
                        runCatching { online.publish(card.copy(updatedAt = now)) }
                            .onSuccess {
                                lastPublished = card
                                lastAt = now
                                published = card.week to card.tier
                            }
                    }
                }
        }
    }

    private fun toCard(account: Account, me: LeaderboardEntry): RemotePlayer {
        val s = me.score
        val joinedAt = account.leagueHistory.lastOrNull()?.let { LeagueCalendar.end(it.week) }
            ?: account.profile.createdAt
        return RemotePlayer(
            displayName = account.profile.displayName,
            handle = account.profile.handle,
            emoji = account.profile.avatar.emoji,
            shape = account.profile.avatar.shape,
            hue = account.profile.avatar.hue,
            bio = account.profile.bio,
            rating = s.rating,
            reward = s.reward,
            risk = s.risk,
            consistency = s.consistency,
            tier = account.league.name,
            closedTrades = s.stats.closedTrades,
            totalTrades = s.stats.totalTrades,
            totalReturn = s.stats.totalReturn,
            maxDrawdown = s.stats.maxDrawdown,
            winRate = s.stats.winRate,
            equity = (me.equity * 100).roundToLong() / 100.0,
            startingBalance = account.startingBalance,
            runNumber = account.runNumber,
            createdAt = account.profile.createdAt,
            week = account.leagueWeek,
            weeklyScore = me.weekly.points,
            weeklyReturn = me.weekly.weeklyReturn,
            weeklyClosed = me.weekly.closedTrades,
            joinedAt = joinedAt,
            trades = account.trades.takeLast(OnlineLeague.MAX_PUBLISHED_TRADES).map { it.toRemote() },
        )
    }

    /** A real player from the online league, as a row (their card carries the scores). */
    private fun toEntry(uid: String, p: RemotePlayer): LeaderboardEntry {
        val league = runCatching { Tier.valueOf(p.tier) }.getOrDefault(Tier.BRONZE)
        val stats = PerformanceStats(
            totalReturn = p.totalReturn, maxDrawdown = p.maxDrawdown, winRate = p.winRate, profitFactor = 0.0, sqn = 0.0,
            averageExposure = 0.0, tradeVolatility = 0.0, closedTrades = p.closedTrades, totalTrades = p.totalTrades,
            averageWin = 0.0, averageLoss = 0.0, bestTrade = 0.0, worstTrade = 0.0,
        )
        return LeaderboardEntry(
            rank = 0,
            profile = TraderProfile(
                id = uid, displayName = p.displayName, handle = p.handle, avatar = Avatar(p.emoji, p.shape, p.hue),
                bio = p.bio, createdAt = p.createdAt, isAi = false,
            ),
            score = RiskRewardScore(
                rating = p.rating, reward = p.reward, risk = p.risk, consistency = p.consistency,
                riskProfile = RiskProfile.forRisk(p.risk),
                confidence = (p.closedTrades / ScoreEngine.PLACEMENT_TRADES.toDouble()).coerceAtMost(1.0),
                stats = stats,
            ),
            league = league,
            weekly = WeeklyScore(p.weeklyScore, p.weeklyReturn, p.weeklyClosed),
            equity = p.equity,
            startingBalance = p.startingBalance,
            equityCurve = emptyList(),
            trades = p.trades.map { it.toTrade() },
            positions = emptyList(),
            isCurrentUser = false,
        )
    }

    companion object {
        // Score/return drift is republished at most every 5 minutes (trades publish immediately): each
        // republish makes every player in the league-week download this card on their next check.
        private const val PUBLISH_INTERVAL_MILLIS = 5 * 60_000L
        private const val LIVE_REFRESH_MILLIS = 2_000L
        private const val BROWSE_REFRESH_MILLIS = 15_000L
        private const val WEEK_CHECK_MILLIS = 30_000L
        private const val MAX_FEED_ITEMS = 200
        /** Missed weeks settled at most (beyond this, the player simply resumes). */
        private const val MAX_SETTLED_WEEKS = 8
    }
}

private fun Trade.toRemote() = RemoteTrade(
    id = id, symbol = symbol, side = side.name, qty = quantity, price = price, ts = timestamp,
    pnl = realizedPnl, cost = costBasis, pv = portfolioValue,
)

private fun RemoteTrade.toTrade() = Trade(
    id = id, symbol = symbol, side = if (side == "SELL") TradeSide.SELL else TradeSide.BUY, quantity = qty, price = price,
    timestamp = ts, realizedPnl = pnl, costBasis = cost, portfolioValue = pv,
)
