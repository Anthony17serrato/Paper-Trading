package com.papertrading.domain

import kotlin.math.max

/** What a trader is allowed to do, unlocked by ranking up. */
data class TradingPower(
    val tier: Tier,
    /** Buying power as a multiple of equity. Above 1x the excess is borrowed (margin). */
    val leverage: Double,
    /** Largest single position allowed, as a fraction of equity. */
    val maxPositionFraction: Double,
    /** Stocks with annualised volatility at or below this are tradable. */
    val maxVolatility: Double,
)

/**
 * The game layer: everyone starts every run with the same capital, and climbing the risk-adjusted
 * rankings unlocks more trading power (leverage, bigger positions, wilder stocks). Unlocks are
 * keyed to the *peak* tier of the current run, so a demotion never forces liquidation.
 */
object Progression {
    const val STARTING_BALANCE = 10_000.0

    /** A run ends when equity falls to this fraction of the starting balance. */
    const val BUST_FRACTION = 0.2

    /** Leveraged accounts get margin-called when positions exceed this multiple of allowed exposure. */
    const val MAINTENANCE_BUFFER = 1.15

    fun powerFor(tier: Tier): TradingPower = when (tier) {
        Tier.BRONZE -> TradingPower(tier, leverage = 1.0, maxPositionFraction = 0.25, maxVolatility = 0.35)
        Tier.SILVER -> TradingPower(tier, leverage = 1.25, maxPositionFraction = 0.35, maxVolatility = 0.45)
        Tier.GOLD -> TradingPower(tier, leverage = 1.5, maxPositionFraction = 0.5, maxVolatility = 0.55)
        Tier.PLATINUM -> TradingPower(tier, leverage = 2.0, maxPositionFraction = 0.75, maxVolatility = 1.0)
        Tier.DIAMOND -> TradingPower(tier, leverage = 3.0, maxPositionFraction = 1.0, maxVolatility = 1.0)
        Tier.LEGEND -> TradingPower(tier, leverage = 4.0, maxPositionFraction = 1.5, maxVolatility = 1.0)
    }

    fun power(account: Account): TradingPower = powerFor(account.peakTier)

    fun isUnlocked(stock: Stock, power: TradingPower): Boolean = stock.volatility <= power.maxVolatility + 1e-9

    /** The first tier at which [stock] becomes tradable. */
    fun unlockTier(stock: Stock): Tier = Tier.entries.first { isUnlocked(stock, powerFor(it)) }

    fun limitsFor(account: Account, stock: Stock): OrderLimits {
        val power = power(account)
        return OrderLimits(power.leverage, power.maxPositionFraction, isUnlocked(stock, power))
    }

    /** How much more can be bought right now, given leverage and current exposure. */
    fun buyingPower(account: Account, prices: Map<String, Double>): Double {
        val equity = account.equity(prices)
        return max(0.0, equity * power(account).leverage - account.marketValue(prices))
    }

    /** Largest whole-share buy of [symbol] that respects buying power and the position limit. */
    fun maxBuyQuantity(account: Account, symbol: String, price: Double, prices: Map<String, Double>): Int {
        if (price <= 0 || account.busted) return 0
        val power = power(account)
        val equity = account.equity(prices)
        val held = (account.position(symbol)?.quantity ?: 0) * price
        val byPower = buyingPower(account, prices)
        val byPosition = max(0.0, equity * power.maxPositionFraction - held)
        return ((minOf(byPower, byPosition) + 1e-6) / price).toInt()
    }

    /** A promotion happens when the live tier beats the run's peak. */
    fun promotion(account: Account, currentTier: Tier): Tier? =
        currentTier.takeIf { it > account.peakTier }

    fun isBust(account: Account, prices: Map<String, Double>): Boolean =
        account.equity(prices) <= account.startingBalance * BUST_FRACTION

    /**
     * Enforces margin: if a leveraged account's positions exceed allowed exposure by more than the
     * maintenance buffer, sell the largest positions until it's back within limits. Returns `null`
     * when no action is needed.
     */
    fun marginCall(
        account: Account,
        prices: Map<String, Double>,
        timestamp: Long,
        nextId: () -> String,
    ): Pair<Account, List<Trade>>? {
        if (account.cash >= 0 || account.positions.isEmpty()) return null
        val leverage = power(account).leverage
        fun overLimit(a: Account) = a.marketValue(prices) > a.equity(prices) * leverage
        if (account.marketValue(prices) <= account.equity(prices) * leverage * MAINTENANCE_BUFFER) return null
        return liquidate(account, prices, timestamp, nextId) { overLimit(it) }
    }

    /** Sells everything (used when a run busts). */
    fun liquidateAll(account: Account, prices: Map<String, Double>, timestamp: Long, nextId: () -> String): Pair<Account, List<Trade>> =
        liquidate(account, prices, timestamp, nextId) { it.positions.isNotEmpty() }

    private fun liquidate(
        account: Account,
        prices: Map<String, Double>,
        timestamp: Long,
        nextId: () -> String,
        keepGoing: (Account) -> Boolean,
    ): Pair<Account, List<Trade>> {
        var current = account
        val sold = mutableListOf<Trade>()
        while (current.positions.isNotEmpty() && keepGoing(current)) {
            val largest = current.positions.maxBy { it.quantity * (prices[it.symbol] ?: it.averageCost) }
            val price = prices[largest.symbol] ?: largest.averageCost
            val result = TradingEngine.execute(current, largest.symbol, TradeSide.SELL, largest.quantity, price, prices, timestamp, nextId())
            if (result !is TradeResult.Filled) break
            current = result.account
            sold += result.trade
        }
        return current to sold
    }

    /** Archives the current run and starts a fresh one with the standard starting balance. */
    fun newRun(account: Account, finalEquity: Double, finalRating: Int, now: Long): Account {
        val summary = RunSummary(
            runNumber = account.runNumber,
            startedAt = account.runStartedAt.takeIf { it > 0 } ?: account.profile.createdAt,
            endedAt = now,
            startingBalance = account.startingBalance,
            finalEquity = finalEquity,
            finalRating = finalRating,
            peakTier = account.peakTier,
            trades = account.trades.size,
            busted = account.busted,
        )
        return account.copy(
            startingBalance = STARTING_BALANCE,
            cash = STARTING_BALANCE,
            positions = emptyList(),
            trades = emptyList(),
            equityHistory = listOf(EquityPoint(now, STARTING_BALANCE)),
            runNumber = account.runNumber + 1,
            runStartedAt = now,
            peakTier = Tier.BRONZE,
            busted = false,
            pastRuns = account.pastRuns + summary,
        )
    }
}
