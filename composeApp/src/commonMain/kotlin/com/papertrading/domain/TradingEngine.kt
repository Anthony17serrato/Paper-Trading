package com.papertrading.domain

sealed interface TradeResult {
    data class Filled(val account: Account, val trade: Trade) : TradeResult
    data class Rejected(val reason: TradeRejection) : TradeResult
}

enum class TradeRejection(val message: String) {
    INVALID_QUANTITY("Enter a quantity greater than zero."),
    INVALID_PRICE("This stock has no valid price right now."),
    INSUFFICIENT_FUNDS("Not enough buying power for this order."),
    INSUFFICIENT_SHARES("You don't own enough shares to sell."),
    LOCKED_SYMBOL("Rank up to unlock this stock."),
    POSITION_TOO_LARGE("That would exceed your tier's max position size."),
    RUN_OVER("This run is over. Start a new run to keep trading."),
}

/**
 * Tier-based limits for buys. Without limits, buys are cash-only. With limits, buying power is
 * `equity × leverage − market value` (cash may go negative, i.e. margin).
 */
data class OrderLimits(
    val leverage: Double,
    val maxPositionFraction: Double,
    val symbolUnlocked: Boolean,
)

/**
 * Pure, side-effect free order execution for market orders.
 * Paper trading assumes instant fills at the current price with no commission.
 */
object TradingEngine {

    fun execute(
        account: Account,
        symbol: String,
        side: TradeSide,
        quantity: Int,
        price: Double,
        prices: Map<String, Double>,
        timestamp: Long,
        id: String,
        limits: OrderLimits? = null,
    ): TradeResult {
        if (quantity <= 0) return TradeResult.Rejected(TradeRejection.INVALID_QUANTITY)
        if (!(price > 0.0) || price.isInfinite()) return TradeResult.Rejected(TradeRejection.INVALID_PRICE)

        val equityBefore = account.equity(prices + (symbol to price))
        val existing = account.position(symbol)
        val notional = price * quantity

        return when (side) {
            TradeSide.BUY -> {
                if (limits == null) {
                    if (notional > account.cash + EPSILON) return TradeResult.Rejected(TradeRejection.INSUFFICIENT_FUNDS)
                } else {
                    if (account.busted) return TradeResult.Rejected(TradeRejection.RUN_OVER)
                    if (!limits.symbolUnlocked) return TradeResult.Rejected(TradeRejection.LOCKED_SYMBOL)
                    val marketValue = account.marketValue(prices + (symbol to price))
                    val buyingPower = equityBefore * limits.leverage - marketValue
                    if (notional > buyingPower + EPSILON) return TradeResult.Rejected(TradeRejection.INSUFFICIENT_FUNDS)
                    val positionValue = ((existing?.quantity ?: 0) + quantity) * price
                    if (positionValue > equityBefore * limits.maxPositionFraction + EPSILON) {
                        return TradeResult.Rejected(TradeRejection.POSITION_TOO_LARGE)
                    }
                }
                val newQty = (existing?.quantity ?: 0) + quantity
                val newAvg = ((existing?.costBasis ?: 0.0) + notional) / newQty
                val position = Position(symbol, newQty, newAvg)
                val trade = Trade(
                    id = id, symbol = symbol, side = side, quantity = quantity, price = price,
                    timestamp = timestamp, portfolioValue = equityBefore,
                )
                TradeResult.Filled(
                    account.copy(
                        cash = account.cash - notional,
                        positions = account.positions.upsert(position),
                        trades = account.trades + trade,
                    ),
                    trade,
                )
            }

            TradeSide.SELL -> {
                if (existing == null || existing.quantity < quantity) {
                    return TradeResult.Rejected(TradeRejection.INSUFFICIENT_SHARES)
                }
                val costBasis = existing.averageCost * quantity
                val trade = Trade(
                    id = id, symbol = symbol, side = side, quantity = quantity, price = price,
                    timestamp = timestamp, realizedPnl = notional - costBasis, costBasis = costBasis,
                    portfolioValue = equityBefore,
                )
                val remaining = existing.quantity - quantity
                val positions = if (remaining == 0) {
                    account.positions.filterNot { it.symbol == symbol }
                } else {
                    account.positions.upsert(existing.copy(quantity = remaining))
                }
                TradeResult.Filled(
                    account.copy(cash = account.cash + notional, positions = positions, trades = account.trades + trade),
                    trade,
                )
            }
        }
    }

    /** Largest whole number of shares the account can buy at [price]. */
    fun maxAffordable(cash: Double, price: Double): Int =
        if (price <= 0.0) 0 else ((cash + EPSILON) / price).toInt()

    private fun List<Position>.upsert(position: Position): List<Position> {
        val index = indexOfFirst { it.symbol == position.symbol }
        return if (index < 0) this + position else toMutableList().also { it[index] = position }
    }

    private const val EPSILON = 1e-6
}
