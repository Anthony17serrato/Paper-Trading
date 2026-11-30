package com.papertrading.domain

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tanh

/** Raw performance statistics derived from a trader's history. */
data class PerformanceStats(
    val totalReturn: Double,
    val maxDrawdown: Double,
    val winRate: Double,
    /** Gross profit / gross loss. Capped at [ScoreEngine.PROFIT_FACTOR_CAP]. */
    val profitFactor: Double,
    /** System Quality Number: sqrt(n) * mean(R) / stdev(R), n capped at 100. */
    val sqn: Double,
    /** Average order size as a fraction of portfolio value. */
    val averageExposure: Double,
    /** Standard deviation of per-trade returns. */
    val tradeVolatility: Double,
    val closedTrades: Int,
    val totalTrades: Int,
    val averageWin: Double,
    val averageLoss: Double,
    val bestTrade: Double,
    val worstTrade: Double,
    /** [closedTrades] counted by [Trade.scoreWeight]. */
    val weightedClosedTrades: Double = closedTrades.toDouble(),
)

/**
 * The weekly leagues, lowest to highest. A player's league is their rank in the game and unlocks
 * trading power (see [Progression]); it changes every Friday after the close (see [LeagueRules]).
 */
@Serializable
enum class Tier(val label: String) {
    BRONZE("Bronze"),
    SILVER("Silver"),
    GOLD("Gold"),
    PLATINUM("Platinum"),
    DIAMOND("Diamond"),
    LEGEND("Legend");

    val next: Tier? get() = entries.getOrNull(ordinal + 1)
    val previous: Tier? get() = entries.getOrNull(ordinal - 1)
    val leagueName: String get() = "$label League"
}

enum class RiskProfile(val label: String) {
    CONSERVATIVE("Conservative"),
    BALANCED("Balanced"),
    AGGRESSIVE("Aggressive"),
    HIGH_RISK("High risk");

    companion object {
        fun forRisk(risk: Int): RiskProfile = when {
            risk < 25 -> CONSERVATIVE
            risk < 50 -> BALANCED
            risk < 75 -> AGGRESSIVE
            else -> HIGH_RISK
        }
    }
}

/**
 * The ranked score shown on the leaderboard.
 *
 * - [reward] 0..100: how much the trader earns (return, win rate, profit factor).
 * - [risk] 0..100: how much risk they take to earn it (drawdown, position sizing, loss dispersion).
 * - [consistency] 0..100: statistical quality of the edge (SQN).
 * - [rating] 0..1000: the risk-adjusted composite used for ranking.
 */
data class RiskRewardScore(
    val rating: Int,
    val reward: Int,
    val risk: Int,
    val consistency: Int,
    val riskProfile: RiskProfile,
    /** 0..1 – how much of the rating is backed by data (ramps up with closed trades). */
    val confidence: Double,
    val stats: PerformanceStats,
) {
    val isProvisional: Boolean get() = stats.closedTrades < ScoreEngine.PLACEMENT_TRADES

    /** Reward per unit of risk; higher is better. */
    val rewardToRisk: Double get() = reward / max(risk, 5).toDouble()
}

object ScoreEngine {
    /** Closed trades needed before a trader leaves placement and gets a fully weighted rating. */
    const val PLACEMENT_TRADES = 10
    const val PROFIT_FACTOR_CAP = 5.0
    /** Rating every new trader starts from. */
    const val BASELINE_RATING = 350

    /**
     * [trades] plus every open position as if sold at [prices] now: a scored-only sell (never
     * recorded) carrying the gain or loss since purchase. Held positions then count like closed
     * trades, so scores move with prices instead of only when you sell. Positions without a price
     * are valued at cost.
     */
    fun withOpenPositions(
        trades: List<Trade>,
        positions: List<Position>,
        prices: Map<String, Double>,
        timestamp: Long,
        portfolioValue: Double,
    ): List<Trade> = trades + positions.map { p ->
        val price = prices[p.symbol] ?: p.averageCost
        Trade(
            id = "open-${p.symbol}",
            symbol = p.symbol,
            side = TradeSide.SELL,
            quantity = p.quantity,
            price = price,
            timestamp = timestamp,
            realizedPnl = (price - p.averageCost) * p.quantity,
            costBasis = p.costBasis,
            portfolioValue = portfolioValue,
        )
    }

    fun score(
        trades: List<Trade>,
        equityCurve: List<Double>,
        startingBalance: Double,
        /** Closed trades for full confidence; fewer blend towards [BASELINE_RATING]. */
        placementTrades: Int = PLACEMENT_TRADES,
    ): RiskRewardScore {
        val stats = stats(trades, equityCurve, startingBalance)

        // Reward: 40% total return, 25% win rate, 35% profit factor.
        val returnScore = squash(stats.totalReturn, scale = 0.30)
        val profitFactorScore = if (stats.closedTrades == 0) 0.5 else ((stats.profitFactor - 0.5) / 2.0).clamp01()
        val winScore = if (stats.closedTrades == 0) 0.5 else stats.winRate
        val reward = 0.40 * returnScore + 0.25 * winScore + 0.35 * profitFactorScore

        // Risk: 45% max drawdown, 30% position sizing, 25% dispersion of trade returns.
        val risk = 0.45 * (stats.maxDrawdown / 0.40).clamp01() +
            0.30 * (stats.averageExposure / 0.50).clamp01() +
            0.25 * (stats.tradeVolatility / 0.15).clamp01()

        // Consistency: statistical quality of the edge.
        val consistency = if (stats.closedTrades < 2) 0.5 else squash(stats.sqn, scale = 2.0)

        // Risk-adjusted composite. Reward is discounted by the risk taken to earn it.
        val raw = 0.45 * reward * (1.0 - 0.5 * risk) +
            0.35 * consistency +
            0.20 * (1.0 - risk)
        // Weighted, so trades that count less (positions carried into a week) back the score less.
        val confidence = min(1.0, stats.weightedClosedTrades / placementTrades.toDouble())
        val baseline = BASELINE_RATING / 1000.0
        val rating = (1000 * (confidence * raw + (1 - confidence) * baseline)).roundToInt().coerceIn(0, 1000)

        val riskInt = (risk * 100).roundToInt()
        return RiskRewardScore(
            rating = rating,
            reward = (reward * 100).roundToInt(),
            risk = riskInt,
            consistency = (consistency * 100).roundToInt(),
            riskProfile = RiskProfile.forRisk(riskInt),
            confidence = confidence,
            stats = stats,
        )
    }

    fun stats(trades: List<Trade>, equityCurve: List<Double>, startingBalance: Double): PerformanceStats {
        // Closed trades count by their scoreWeight (1 unless the weekly score weighs them down).
        val closed = trades.filter { it.side == TradeSide.SELL }
        val returns = closed.mapNotNull { it.tradeReturn }
        val weighted = closed.mapNotNull { t -> t.tradeReturn?.let { it to t.scoreWeight } }
        val wins = closed.filter { it.realizedPnl > 0 }
        val losses = closed.filter { it.realizedPnl < 0 }
        val totalWeight = closed.sumOf { it.scoreWeight }
        val grossProfit = wins.sumOf { it.realizedPnl * it.scoreWeight }
        val grossLoss = abs(losses.sumOf { it.realizedPnl * it.scoreWeight })

        val profitFactor = when {
            grossLoss > 0 -> min(grossProfit / grossLoss, PROFIT_FACTOR_CAP)
            grossProfit > 0 -> PROFIT_FACTOR_CAP
            else -> 0.0
        }

        val mean = weighted.weightedMean()
        val sd = weighted.weightedStdev()
        val sqn = if (returns.size >= 2 && sd > 1e-9) sqrt(min(returns.size, 100).toDouble()) * mean / sd else 0.0

        val exposures = trades.filter { it.side == TradeSide.BUY && it.portfolioValue > 0 }
            .map { it.notional / it.portfolioValue }

        val finalEquity = equityCurve.lastOrNull() ?: startingBalance
        return PerformanceStats(
            totalReturn = if (startingBalance > 0) finalEquity / startingBalance - 1 else 0.0,
            maxDrawdown = maxDrawdown(listOf(startingBalance) + equityCurve),
            winRate = if (totalWeight <= 0) 0.0 else wins.sumOf { it.scoreWeight } / totalWeight,
            profitFactor = profitFactor,
            sqn = sqn,
            averageExposure = exposures.average0(),
            tradeVolatility = sd,
            closedTrades = closed.size,
            totalTrades = trades.size,
            averageWin = wins.mapNotNull { it.tradeReturn }.average0(),
            averageLoss = losses.mapNotNull { it.tradeReturn }.average0(),
            bestTrade = returns.maxOrNull() ?: 0.0,
            worstTrade = returns.minOrNull() ?: 0.0,
            weightedClosedTrades = totalWeight,
        )
    }

    /** Largest peak-to-trough decline as a positive fraction. */
    fun maxDrawdown(curve: List<Double>): Double {
        var peak = Double.NEGATIVE_INFINITY
        var worst = 0.0
        for (value in curve) {
            if (value > peak) peak = value
            if (peak > 0) worst = max(worst, (peak - value) / peak)
        }
        return worst
    }

    /** Maps any real number into 0..1 with 0 -> 0.5. */
    private fun squash(x: Double, scale: Double): Double = 0.5 + 0.5 * tanh(x / scale)

    private fun Double.clamp01(): Double = coerceIn(0.0, 1.0)

    private fun List<Double>.average0(): Double = if (isEmpty()) 0.0 else sum() / size

    /** Mean of (value, weight) pairs. */
    private fun List<Pair<Double, Double>>.weightedMean(): Double {
        val w = sumOf { it.second }
        return if (w <= 0) 0.0 else sumOf { it.first * it.second } / w
    }

    /** Sample standard deviation of (value, weight) pairs (unbiased when every weight is 1). */
    private fun List<Pair<Double, Double>>.weightedStdev(): Double {
        if (size < 2) return 0.0
        val w = sumOf { it.second }
        if (w <= 0) return 0.0
        val m = weightedMean()
        return sqrt(sumOf { it.second * (it.first - m) * (it.first - m) } / w * size / (size - 1))
    }

}
