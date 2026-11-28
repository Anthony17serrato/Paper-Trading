package com.papertrading.data

import com.papertrading.domain.Account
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
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.random.Random

sealed interface SessionState {
    data object Loading : SessionState
    data object Onboarding : SessionState
    data class Active(val account: Account) : SessionState
}

/** Owns the signed-in trader's account: profile, cash, positions, trade history and equity curve. */
class TradingRepository(
    private val store: StateStore,
    private val market: MarketDataSource,
    private val scope: CoroutineScope,
    private val clock: () -> Long = ::nowMillis,
) {
    private val state = MutableStateFlow<PersistedState?>(null)

    private val _tradeEvents = MutableSharedFlow<TradeEvent>(extraBufferCapacity = 16)

    /** The user's own fills, so they appear in the live league feed. */
    val tradeEvents: SharedFlow<TradeEvent> = _tradeEvents.asSharedFlow()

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
        }
    }

    fun createProfile(
        displayName: String,
        handle: String,
        avatar: Avatar,
        bio: String,
        riskAppetite: RiskAppetite,
        startingBalance: Double,
    ) {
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
        val now = clock()
        val result = TradingEngine.execute(
            account = account,
            symbol = symbol,
            side = side,
            quantity = quantity,
            price = price,
            prices = quotes.mapValues { it.value.price },
            timestamp = now,
            id = "t-$now-" + Random.nextInt(0, 1_000_000),
        )
        if (result is TradeResult.Filled) {
            state.update { it?.copy(account = result.account) }
            recordEquity(force = true)
            _tradeEvents.tryEmit(TradeEvent(account.profile.id, result.trade))
        }
        return result
    }

    /** Keeps the profile but wipes cash, positions and history back to the starting balance. */
    fun resetPortfolio() {
        val now = clock()
        state.update { s ->
            val account = s?.account ?: return@update s
            s.copy(
                account = account.copy(
                    cash = account.startingBalance,
                    positions = emptyList(),
                    trades = emptyList(),
                    equityHistory = listOf(EquityPoint(now, account.startingBalance)),
                ),
            )
        }
    }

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
        const val MAX_EQUITY_POINTS = 1_000
    }
}
