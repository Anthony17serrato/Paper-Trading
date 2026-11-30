package com.papertrading.domain

import kotlinx.serialization.Serializable

@Serializable
enum class TradeSide { BUY, SELL }

@Serializable
enum class RiskAppetite(val label: String) {
    CONSERVATIVE("Conservative"),
    BALANCED("Balanced"),
    AGGRESSIVE("Aggressive"),
}

/** A tradable instrument in the (simulated) market. */
data class Stock(
    val symbol: String,
    val name: String,
    val sector: Sector,
    val basePrice: Double,
    /** Annualised volatility (sigma) used by the price simulator. */
    val volatility: Double,
    /** Annualised drift (mu) used by the price simulator. */
    val drift: Double,
)

enum class Sector(val label: String) {
    TECH("Tech"),
    HEALTH("Health"),
    ENERGY("Energy"),
    FINANCE("Finance"),
    CONSUMER("Consumer"),
    INDUSTRIAL("Industrial"),
    FUNDS("ETF"),
    OTHER("Other"),
}

/** Live price for a [Stock] plus a rolling window of recent prices (oldest first). */
data class Quote(
    val stock: Stock,
    val price: Double,
    /** Reference price the change is measured against (previous close for live data). */
    val open: Double,
    /** Recent intraday prices, oldest first. */
    val history: List<Double>,
    /** Daily closes (oldest first), when the source provides them. */
    val dailyCloses: List<Double> = emptyList(),
    /** True when prices come from real market data (real-time or delayed). */
    val isLive: Boolean = false,
    /** True for free delayed (~15 min) prices rather than real-time. */
    val isDelayed: Boolean = false,
    /** True while the chart (intraday and daily closes) hasn't loaded yet. */
    val chartPending: Boolean = false,
) {
    val symbol: String get() = stock.symbol
    val change: Double get() = price - open
    val changePercent: Double get() = if (open == 0.0) 0.0 else change / open
}

@Serializable
data class Avatar(
    val emoji: String,
    /** Index into the avatar shape palette (Material expressive shapes). */
    val shape: Int,
    /** Hue in degrees, 0..360. */
    val hue: Float,
)

@Serializable
data class TraderProfile(
    val id: String,
    val displayName: String,
    val handle: String,
    val avatar: Avatar,
    val bio: String = "",
    val riskAppetite: RiskAppetite = RiskAppetite.BALANCED,
    val createdAt: Long,
    /** AI-controlled league filler. Always labelled in the UI and retired as real users arrive. */
    val isAi: Boolean = false,
)

@Serializable
data class Trade(
    val id: String,
    val symbol: String,
    val side: TradeSide,
    val quantity: Int,
    val price: Double,
    val timestamp: Long,
    /** Realised profit/loss. Only non-zero for sells. */
    val realizedPnl: Double = 0.0,
    /** Cost basis of the shares closed by a sell (avg cost * qty). */
    val costBasis: Double = 0.0,
    /** Total portfolio value immediately before the trade (used for exposure / risk). */
    val portfolioValue: Double = 0.0,
    /**
     * How much this closed trade counts in a score (1 = fully). Scoring-only, never stored: the
     * weekly score gives positions opened before the week [LeagueRules.CARRIED_WEIGHT].
     */
    @kotlinx.serialization.Transient val scoreWeight: Double = 1.0,
) {
    val notional: Double get() = price * quantity
    /** Return on the closed lot for sells, `null` for buys. */
    val tradeReturn: Double? get() = if (side == TradeSide.SELL && costBasis > 0) realizedPnl / costBasis else null
}

@Serializable
data class Position(
    val symbol: String,
    val quantity: Int,
    val averageCost: Double,
) {
    val costBasis: Double get() = averageCost * quantity
}

@Serializable
data class EquityPoint(val timestamp: Long, val equity: Double)

@Serializable
data class Account(
    val profile: TraderProfile,
    val startingBalance: Double,
    val cash: Double,
    val positions: List<Position> = emptyList(),
    val trades: List<Trade> = emptyList(),
    val equityHistory: List<EquityPoint> = emptyList(),
    /** 1-based run counter. Starting a new run archives the current one into [pastRuns]. */
    val runNumber: Int = 1,
    val runStartedAt: Long = 0,
    /** Current weekly league. Unlocks trading power; moves up/down every Friday after the close. */
    val league: Tier = Tier.BRONZE,
    /** The league week [league] applies to (see [LeagueCalendar]); -1 until first placed. */
    val leagueWeek: Long = -1,
    /** Equity at the start of [leagueWeek], the baseline for the weekly score. */
    val weekStartEquity: Double = 0.0,
    /** Highest league reached this run. */
    val peakTier: Tier = Tier.BRONZE,
    /** Finished weeks, newest last. */
    val leagueHistory: List<LeagueResult> = emptyList(),
    /** Latest finished week the player has seen the result screen for. */
    val lastSeenResultWeek: Long = -1,
    /** Set when equity collapses: the run is over and trading is disabled. */
    val busted: Boolean = false,
    val pastRuns: List<RunSummary> = emptyList(),
) {
    fun position(symbol: String): Position? = positions.firstOrNull { it.symbol == symbol }

    fun marketValue(prices: Map<String, Double>): Double =
        positions.sumOf { it.quantity * (prices[it.symbol] ?: it.averageCost) }

    fun equity(prices: Map<String, Double>): Double = cash + marketValue(prices)

    /** The newest finished week whose result hasn't been shown yet. */
    val unseenResult: LeagueResult? get() = leagueHistory.lastOrNull()?.takeIf { it.week > lastSeenResultWeek }
}

/** An archived run, shown in the trader's career history. */
@Serializable
data class RunSummary(
    val runNumber: Int,
    val startedAt: Long,
    val endedAt: Long,
    val startingBalance: Double,
    val finalEquity: Double,
    val finalRating: Int,
    val peakTier: Tier,
    val trades: Int,
    val busted: Boolean,
) {
    val totalReturn: Double get() = if (startingBalance > 0) finalEquity / startingBalance - 1 else 0.0
}
