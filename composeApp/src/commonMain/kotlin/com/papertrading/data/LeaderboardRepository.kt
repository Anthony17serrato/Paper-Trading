package com.papertrading.data

import com.papertrading.domain.Account
import com.papertrading.domain.Quote
import com.papertrading.domain.RiskRewardScore
import com.papertrading.domain.ScoreEngine
import com.papertrading.domain.Trade
import com.papertrading.domain.TraderProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.stateIn

data class LeaderboardEntry(
    val rank: Int,
    val profile: TraderProfile,
    val score: RiskRewardScore,
    val equity: Double,
    val startingBalance: Double,
    val equityCurve: List<Double>,
    val trades: List<Trade>,
    val isCurrentUser: Boolean,
) {
    val totalReturn: Double get() = score.stats.totalReturn
}

/**
 * Ranks every trader in the league by risk-adjusted rating. Rivals are scored once; the signed-in
 * user is re-scored live as prices move.
 */
class LeaderboardRepository(
    competitors: List<Account>,
    trading: TradingRepository,
    market: MarketDataSource,
    scope: CoroutineScope,
) {
    private val rivals: List<LeaderboardEntry> by lazy {
        competitors.map { account ->
            val curve = account.equityHistory.map { it.equity }
            LeaderboardEntry(
                rank = 0,
                profile = account.profile,
                score = ScoreEngine.score(account.trades, curve, account.startingBalance),
                equity = curve.lastOrNull() ?: account.startingBalance,
                startingBalance = account.startingBalance,
                equityCurve = curve,
                trades = account.trades,
                isCurrentUser = false,
            )
        }
    }

    val entries: StateFlow<List<LeaderboardEntry>> = combine(
        trading.account,
        market.quotes.sample(LIVE_REFRESH_MILLIS).onStart { emit(market.quotes.value) },
    ) { account, quotes -> rank(account, quotes) }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    private fun rank(account: Account?, quotes: Map<String, Quote>): List<LeaderboardEntry> {
        val all = if (account == null) rivals else rivals + scoreUser(account, quotes)
        return all
            .sortedWith(compareByDescending<LeaderboardEntry> { it.score.rating }.thenByDescending { it.totalReturn })
            .mapIndexed { index, entry -> entry.copy(rank = index + 1) }
    }

    private fun scoreUser(account: Account, quotes: Map<String, Quote>): LeaderboardEntry {
        val equity = account.equity(quotes.mapValues { it.value.price })
        val curve = account.equityHistory.map { it.equity } + equity
        return LeaderboardEntry(
            rank = 0,
            profile = account.profile,
            score = ScoreEngine.score(account.trades, curve, account.startingBalance),
            equity = equity,
            startingBalance = account.startingBalance,
            equityCurve = curve,
            trades = account.trades,
            isCurrentUser = true,
        )
    }

    private companion object {
        const val LIVE_REFRESH_MILLIS = 2_000L
    }
}
