package com.papertrading.data

import com.papertrading.data.remote.HandleClaim
import com.papertrading.domain.Handles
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
import com.papertrading.domain.LeagueSeating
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
import com.papertrading.data.feed.AiLeague
import com.papertrading.data.feed.Rival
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
import kotlinx.coroutines.flow.filterNotNull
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
    /**
     * When it appeared in the feed. The app runs on a ~15-minute delay (prices and AI trades alike),
     * so ages and the "fresh" highlight are measured from here, not from the trade's own time.
     */
    val shownAt: Long = trade.timestamp,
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
    /** The AI league from the feed: real trades at real prices, revealed over each window. */
    private val ai: AiLeague,
    private val trading: TradingRepository,
    private val market: MarketDataSource,
    private val online: OnlineLeague,
    private val scope: CoroutineScope,
    private val clock: () -> Long = ::nowMillis,
) {
    private val week = MutableStateFlow(LeagueCalendar.weekOf(clock()))

    /** The player's current league (the AI league refreshes it every minute). */
    val myLeague: StateFlow<Tier> = trading.account
        .map { it?.league ?: Tier.BRONZE }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, Tier.BRONZE)

    private val aiRivals = ai.rivals.sample(LIVE_REFRESH_MILLIS).onStart { emit(ai.rivals.value) }

    /** Everyone, ranked by career rating. */
    val entries: StateFlow<List<LeaderboardEntry>> = combine(
        trading.account,
        aiRivals,
        market.quotes.sample(LIVE_REFRESH_MILLIS).onStart { emit(market.quotes.value) },
        online.allTimePlayers,
        trading.retiredAiIds,
    ) { account, rivals, quotes, players, retired -> rankAllTime(account, rivals.values.flatten(), quotes, players, retired) }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Your league's group this week, ranked by weekly score. */
    val myGroup: StateFlow<LeagueGroup?> = combine(
        trading.account,
        aiRivals,
        market.quotes.sample(LIVE_REFRESH_MILLIS).onStart { emit(market.quotes.value) },
        online.leaguePlayers,
        week,
    ) { account, rivals, quotes, players, currentWeek ->
        account?.let { buildGroup(it, rivals[it.league].orEmpty(), quotes, players, currentWeek, it.league) }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.Eagerly, null)

    private val _feed = MutableStateFlow<List<FeedItem>>(emptyList())
    private var feedFor: Pair<Tier, Long>? = null

    /** Most recent trades in your league, newest first. */
    val feed: StateFlow<List<FeedItem>> = _feed.asStateFlow()

    init {
        // Keep retired AI out of the feed.
        scope.launch {
            trading.retiredAiIds.collect { retired ->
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
        // History: trades the group made before the app opened (the streams below only add new ones).
        scope.launch {
            myGroup.filterNotNull()
                .map { group -> group to group.members.sumOf { it.trades.size } }
                .distinctUntilChanged { a, b -> a.first.league == b.first.league && a.first.week == b.first.week && a.second == b.second && a.first.members.size == b.first.members.size }
                .collect { (group, _) ->
                    // A new league or week means a new feed.
                    val key = group.league to group.week
                    if (key != feedFor) {
                        feedFor = key
                        _feed.value = emptyList()
                    }
                    addToFeed(history(group))
                }
        }
        scope.launch {
            merge(ai.events, trading.tradeEvents).collect { event ->
                // Only trades by members of the player's own group reach their feed.
                val group = myGroup.value
                val entry = group?.members?.firstOrNull { it.profile.id == event.traderId }
                    ?: entries.value.firstOrNull { it.profile.id == event.traderId && it.isCurrentUser }
                    ?: return@collect
                addToFeed(listOf(FeedItem(event.trade, entry.profile, entry.rank, entry.league, entry.score.rating, entry.isCurrentUser, event.shownAt)))
            }
        }
        // Real players' trades in this league.
        scope.launch {
            online.newTrades.collect { (uid, remote) ->
                val entry = myGroup.value?.members?.firstOrNull { it.profile.id == uid }
                    ?: online.leaguePlayers.value[uid]?.let { toEntry(uid, it) }
                    ?: return@collect
                addToFeed(listOf(FeedItem(remote.toTrade(), entry.profile, entry.rank, entry.league, entry.score.rating, isCurrentUser = false)))
            }
        }
        startPublishing()
    }

    /** Adds [items] the feed doesn't have yet (by trader and trade), newest first. */
    private fun addToFeed(items: List<FeedItem>) {
        if (items.isEmpty()) return
        _feed.update { feed ->
            val have = feed.mapTo(HashSet()) { it.profile.id to it.trade.id }
            val added = items.filter { (it.profile.id to it.trade.id) !in have }
            if (added.isEmpty()) feed else (added + feed).sortedByDescending { it.shownAt }.take(MAX_FEED_ITEMS)
        }
    }

    /** The group's trades from the last [FEED_HISTORY_MILLIS], stamped with each trader's current rank. */
    private fun history(group: LeagueGroup): List<FeedItem> {
        val since = clock() - FEED_HISTORY_MILLIS
        return group.members.flatMap { m ->
            m.trades.filter { it.timestamp >= since }.map { trade ->
                val shownAt = if (m.profile.isAi) ai.shownAt(group.league, trade.timestamp) else trade.timestamp
                FeedItem(trade, m.profile, m.rank, m.league, m.score.rating, m.isCurrentUser, shownAt)
            }
        }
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
                val rivals = ai.rivals.value[league] ?: ai.leagueAt(league, clock()).orEmpty()
                emit(buildGroup(null, rivals, market.quotes.value, players, currentWeek, league))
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

        // Settle only on real data: prices loaded (else holdings are valued at cost and the week's
        // return reads 0%), and the AI league and online league actually read (else the player is
        // ranked against nobody, "#1 of 1"). Otherwise wait for the next check.
        if (market.status.value !is MarketStatus.Delayed || market.quotes.value.isEmpty()) return

        val results = mutableListOf<LeagueResult>()
        var league = account.league
        var settleWeek = account.leagueWeek
        // The week the player was active in: final standings at the close.
        val weekEnd = LeagueCalendar.end(settleWeek)
        // The AI as they stood at the close: every published trade up to then.
        val rivals = (ai.leagueAt(league, cutoff = weekEnd) ?: return)
            .filter { it.account.profile.id !in trading.retiredAiIds.value }
        val humans = online.fetchLeagueOrNull(settleWeek, league.name) ?: return
        val final = buildGroup(account, rivals, market.quotes.value, humans, settleWeek, league, now = weekEnd)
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
     * Builds a weekly group the same way on every device (docs/FEED.md, "Seats"):
     * 1. Real players in the league-week, including [account], ordered by join time then uid, are
     *    split into groups of [LeagueRules.GROUP_SIZE]. You're in the group containing your seat
     *    (browsing shows the last group).
     * 2. Only the last group can have empty seats, and AI fill them in the league's published order.
     *    So real players always take seats from AI, one by one, as they join.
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
        val others = players
            .filter { (_, p) -> p.week == currentWeek && p.tier == league.name }
            .mapValues { (uid, p) -> toEntry(uid, p) to p.joinedAt }
        val myId = if (me != null) online.uid ?: ME else null
        val seating = LeagueSeating.groupFor(
            others.map { (uid, v) -> LeagueSeating.Seat(v.second, uid) } +
                listOfNotNull(myId?.let { LeagueSeating.Seat(joinedAt(account!!), it) }),
            me = myId,
        )
        val mine = seating.players.mapNotNull { seat -> if (seat.id == myId) me else others[seat.id]?.first }
        val aiSeats = seating.aiSeats
        val retired = trading.retiredAiIds.value
        val ai = rivals
            .filter { it.league == league && it.account.profile.id !in retired }
            .take(aiSeats)
            .map { score(it.account, prices, league, currentWeek, now, isCurrentUser = false) }
        val members = mine + ai
        val ranked = LeagueStandings.rank(members.map { GroupMember(it, it.weekly) })
            .map { (rank, member) -> member.item.copy(rank = rank) }
        return LeagueGroup(league, currentWeek, ranked)
    }

    /** When the player took their seat in this week's league (published as `joinedAt`, so every device agrees). */
    private fun joinedAt(account: Account): Long =
        account.leagueHistory.lastOrNull()?.let { LeagueCalendar.end(it.week) } ?: account.profile.createdAt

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
        val ai = rivals
            .filter { it.account.profile.id !in retired }
            .map { score(it.account, prices, it.league, currentWeek, now, isCurrentUser = false) }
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
            // Open positions count at today's prices, so ratings move with the market, not only on sells.
            score = ScoreEngine.score(
                ScoreEngine.withOpenPositions(account.trades, account.positions, prices, now, equity),
                curve,
                account.startingBalance,
            ),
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
            // The handle this device holds in `handles/`; cards are only accepted with a handle you hold.
            var claimedHandle: String? = null
            combine(trading.account, myGroup) { account, group -> account to group?.me }
                .collect { (account, me) ->
                    if (account == null) {
                        published?.let { (w, league) -> runCatching { online.remove(w, league, claimedHandle) } }
                        published = null
                        lastPublished = null
                        claimedHandle = null
                        return@collect
                    }
                    me ?: return@collect
                    val handle = account.profile.handle
                    if (handle != claimedHandle) {
                        when (online.claimHandle(handle, release = claimedHandle)) {
                            HandleClaim.Claimed -> claimedHandle = handle
                            // Taken by someone else (a profile made before handles were reserved):
                            // move to the closest free handle; the profile update publishes again.
                            HandleClaim.Taken -> {
                                val taken = online.handlesStartingWith(Handles.stem(handle)) ?: return@collect
                                val aiHandles = ai.rivals.value.values.flatten().mapTo(HashSet()) { it.account.profile.handle }
                                val next = Handles.nextAvailable(handle, taken + aiHandles + handle)
                                trading.updateProfile { it.copy(handle = next) }
                                return@collect
                            }
                            is HandleClaim.Failed -> return@collect // Retried on the next update.
                        }
                    }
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
        val joinedAt = joinedAt(account)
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
        private const val FEED_HISTORY_MILLIS = 7 * 24 * 3_600_000L
        /** Missed weeks settled at most (beyond this, the player simply resumes). */
        private const val MAX_SETTLED_WEEKS = 8
        /** This device's seat id before it has a Firebase uid (offline league). */
        private const val ME = "me"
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
