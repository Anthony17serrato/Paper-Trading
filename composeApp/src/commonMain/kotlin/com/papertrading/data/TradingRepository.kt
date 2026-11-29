package com.papertrading.data

import com.papertrading.data.remote.FirebaseSession
import com.papertrading.domain.Account
import com.papertrading.domain.LeagueCalendar
import com.papertrading.domain.LeagueResult
import com.papertrading.domain.Progression
import com.papertrading.domain.ScoreEngine
import com.papertrading.domain.Tier
import com.papertrading.domain.Trade
import com.papertrading.domain.TradingPower
import com.papertrading.domain.Avatar
import com.papertrading.domain.EquityPoint
import com.papertrading.domain.RiskAppetite
import com.papertrading.domain.TradeRejection
import com.papertrading.domain.TradeResult
import com.papertrading.domain.TradeSide
import com.papertrading.domain.TraderProfile
import com.papertrading.domain.TradingEngine
import com.papertrading.util.nowMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.random.Random

/** Moments in the game worth interrupting the player for. */
sealed interface GameEvent {
    /** A league week finished: promoted, stayed or demoted. [power] is the trading power from now on. */
    data class WeekFinished(val result: LeagueResult, val power: TradingPower) : GameEvent
    /** A leveraged account breached maintenance and these positions were sold. */
    data class MarginCall(val sold: List<Trade>) : GameEvent
    /** Equity collapsed; the run is over. */
    data class Busted(val runNumber: Int, val finalEquity: Double) : GameEvent
}

sealed interface SessionState {
    data object Loading : SessionState
    data object Onboarding : SessionState
    data class Active(val account: Account) : SessionState
}

/** Owns the signed-in trader's account: profile, cash, positions, trade history and equity curve. */
class TradingRepository(
    private val store: StateStore,
    /** Provider (not instance) because the market hub itself depends on this repository's settings. */
    private val marketProvider: () -> MarketDataSource,
    private val scope: CoroutineScope,
    private val clock: () -> Long = ::nowMillis,
) {
    private val state = MutableStateFlow<PersistedState?>(null)
    private val market: MarketDataSource get() = marketProvider()

    private val _tradeEvents = MutableSharedFlow<TradeEvent>(extraBufferCapacity = 16)

    /** The user's own fills, so they appear in the live league feed. */
    val tradeEvents: SharedFlow<TradeEvent> = _tradeEvents.asSharedFlow()

    private val _gameEvents = MutableSharedFlow<GameEvent>(replay = 1, extraBufferCapacity = 8)

    /** Promotions, margin calls and busts, for celebratory / warning dialogs. */
    val gameEvents: SharedFlow<GameEvent> = _gameEvents.asSharedFlow()

    val session: StateFlow<SessionState> = state
        .map { s ->
            when {
                s == null -> SessionState.Loading
                s.account == null -> SessionState.Onboarding
                else -> SessionState.Active(s.account)
            }
        }
        .stateIn(scope, SharingStarted.Eagerly, SessionState.Loading)

    val account: StateFlow<Account?> = state
        .map { it?.account }
        .stateIn(scope, SharingStarted.Eagerly, null)

    /** AI profiles retired from the league, persisted so they stay deleted. */
    val retiredAiIds: StateFlow<Set<String>> = state
        .map { it?.retiredAiIds ?: emptySet() }
        .stateIn(scope, SharingStarted.Eagerly, emptySet())

    /** Suspends until saved state has loaded. */
    suspend fun awaitLoaded() {
        state.first { it != null }
    }

    val firebaseSession: FirebaseSession? get() = state.value?.firebaseSession

    fun saveFirebaseSession(session: FirebaseSession) {
        state.update { it?.copy(firebaseSession = session) }
    }

    fun retireAi(ids: Set<String>) {
        if (ids.isEmpty()) return
        state.update { it?.copy(retiredAiIds = it.retiredAiIds + ids) }
    }

    val settings: StateFlow<AppSettings> = state
        .map { it?.settings ?: AppSettings() }
        .stateIn(scope, SharingStarted.Eagerly, AppSettings())

    fun start() {
        scope.launch {
            val loaded = store.load() ?: PersistedState()
            state.value = loaded
            // Persist every change (debounced) made after the initial load.
            launch {
                state.filterNotNull().filter { it !== loaded }.debounce(300).collect { store.save(it) }
            }
            // Periodically sample equity so the portfolio chart and drawdown reflect price moves.
            launch {
                while (isActive) {
                    delay(EQUITY_SAMPLE_MILLIS)
                    recordEquity(force = false)
                }
            }
            // Game rules that depend on live prices: margin calls, busts and promotions.
            launch {
                while (isActive) {
                    delay(RULES_CHECK_MILLIS)
                    enforceRules()
                }
            }
        }
    }

    fun createProfile(
        displayName: String,
        handle: String,
        avatar: Avatar,
        bio: String,
        riskAppetite: RiskAppetite,
    ) {
        val startingBalance = Progression.STARTING_BALANCE
        val now = clock()
        val profile = TraderProfile(
            id = "user-" + Random.nextLong().toULong().toString(16),
            displayName = displayName.trim(),
            handle = handle.trim().removePrefix("@").lowercase(),
            avatar = avatar,
            bio = bio.trim(),
            riskAppetite = riskAppetite,
            createdAt = now,
        )
        val account = Account(
            profile = profile,
            startingBalance = startingBalance,
            cash = startingBalance,
            equityHistory = listOf(EquityPoint(now, startingBalance)),
            runStartedAt = now,
            leagueWeek = LeagueCalendar.weekOf(now),
            weekStartEquity = startingBalance,
        )
        state.update { (it ?: PersistedState()).copy(account = account) }
    }

    fun updateProfile(transform: (TraderProfile) -> TraderProfile) {
        state.update { s -> s?.copy(account = s.account?.let { it.copy(profile = transform(it.profile)) }) }
    }

    fun placeOrder(symbol: String, side: TradeSide, quantity: Int): TradeResult {
        val quotes = market.quotes.value
        val price = quotes[symbol]?.price ?: return TradeResult.Rejected(TradeRejection.INVALID_PRICE)
        val account = state.value?.account ?: return TradeResult.Rejected(TradeRejection.INVALID_PRICE)
        val stock = quotes.getValue(symbol).stock
        val now = clock()
        val result = TradingEngine.execute(
            account = account,
            symbol = symbol,
            side = side,
            quantity = quantity,
            price = price,
            prices = quotes.mapValues { it.value.price },
            timestamp = now,
            id = nextTradeId(),
            limits = Progression.limitsFor(account, stock),
        )
        if (result is TradeResult.Filled) {
            state.update { it?.copy(account = result.account) }
            recordEquity(force = true)
            _tradeEvents.tryEmit(TradeEvent(account.profile.id, result.trade))
            enforceRules()
        }
        return result
    }

    /** Archives the current run (keeping profile and career) and restarts at the standard balance. */
    fun startNewRun() {
        val prices = market.quotes.value.mapValues { it.value.price }
        val now = clock()
        state.update { s ->
            val account = s?.account ?: return@update s
            val equity = account.equity(prices)
            val rating = currentScore(account, prices).rating
            s.copy(account = Progression.newRun(account, equity, rating, now))
        }
    }

    private fun currentScore(account: Account, prices: Map<String, Double>) =
        ScoreEngine.score(account.trades, account.equityHistory.map { it.equity } + account.equity(prices), account.startingBalance)

    /** Applies price-dependent game rules. Safe to call often. */
    private fun enforceRules() {
        val prices = market.quotes.value.mapValues { it.value.price }
        if (prices.isEmpty()) return
        val now = clock()
        val events = mutableListOf<GameEvent>()
        val forcedSales = mutableListOf<Trade>()
        state.update { s ->
            events.clear()
            forcedSales.clear()
            var account = s?.account ?: return@update s
            if (account.busted) return@update s

            if (Progression.isBust(account, prices)) {
                val (liquidated, sold) = Progression.liquidateAll(account, prices, now, ::nextTradeId)
                account = liquidated.copy(busted = true)
                forcedSales += sold
                events += GameEvent.Busted(account.runNumber, account.equity(prices))
            } else {
                Progression.marginCall(account, prices, now, ::nextTradeId)?.let { (afterCall, sold) ->
                    account = afterCall
                    forcedSales += sold
                    events += GameEvent.MarginCall(sold)
                }
            }
            if (account === s.account) s else s.copy(account = account)
        }
        val userId = state.value?.account?.profile?.id
        if (userId != null) forcedSales.forEach { _tradeEvents.tryEmit(TradeEvent(userId, it)) }
        events.forEach { _gameEvents.tryEmit(it) }
    }

    /**
     * Applies finished league weeks (computed by the leaderboard from final group standings) and
     * moves the account into [currentWeek] with [weekStartEquity] as the new weekly baseline.
     */
    fun completeWeeks(results: List<LeagueResult>, currentWeek: Long, weekStartEquity: Double) {
        var finished: Account? = null
        state.update { s ->
            val account = s?.account ?: return@update s
            if (account.leagueWeek >= currentWeek) return@update s
            val league = results.lastOrNull()?.newLeague ?: account.league
            val updated = account.copy(
                league = league,
                peakTier = maxOf(account.peakTier, league),
                leagueWeek = currentWeek,
                weekStartEquity = weekStartEquity,
                leagueHistory = (account.leagueHistory + results).takeLast(MAX_LEAGUE_HISTORY),
            )
            finished = updated
            s.copy(account = updated)
        }
        // Celebrate (or commiserate) the most recent finished week the player took part in.
        val account = finished ?: return
        results.lastOrNull()?.let { _gameEvents.tryEmit(GameEvent.WeekFinished(it, Progression.powerFor(account.league))) }
    }

    /** Records that the result screen for [week] (and anything older) has been shown. */
    fun markResultSeen(week: Long) {
        state.update { s -> s?.copy(account = s.account?.let { it.copy(lastSeenResultWeek = maxOf(it.lastSeenResultWeek, week)) }) }
    }

    /** Debug: un-dismisses the most recent weekly result so the full-screen result shows again. */
    fun replayLastResult() {
        state.update { s ->
            s?.copy(account = s.account?.let { a -> a.leagueHistory.lastOrNull()?.let { a.copy(lastSeenResultWeek = it.week - 1) } ?: a })
        }
    }

    /** Clears the last game event so it isn't shown again (the flow replays one event). */
    fun acknowledgeGameEvent() {
        _gameEvents.resetReplayCache()
    }

    private fun nextTradeId(): String = "t-${clock()}-" + Random.nextInt(0, 1_000_000)

    fun deleteProfile() {
        state.update { it?.copy(account = null) }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        state.update { it?.copy(settings = transform(it.settings)) }
    }

    private fun recordEquity(force: Boolean) {
        val prices = market.quotes.value.mapValues { it.value.price }
        val now = clock()
        state.update { s ->
            val account = s?.account ?: return@update s
            val last = account.equityHistory.lastOrNull()
            if (!force && last != null && now - last.timestamp < EQUITY_SAMPLE_MILLIS / 2) return@update s
            if (!force && account.positions.isEmpty() && last != null && last.equity == account.cash) return@update s
            val point = EquityPoint(now, account.equity(prices))
            s.copy(account = account.copy(equityHistory = (account.equityHistory + point).takeLast(MAX_EQUITY_POINTS)))
        }
    }

    private companion object {
        const val EQUITY_SAMPLE_MILLIS = 10_000L
        const val RULES_CHECK_MILLIS = 2_000L
        const val MAX_LEAGUE_HISTORY = 52
        const val MAX_EQUITY_POINTS = 1_000
    }
}
