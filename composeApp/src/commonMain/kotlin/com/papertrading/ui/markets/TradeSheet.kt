package com.papertrading.ui.markets

import com.papertrading.ui.components.LocalOnline
import com.papertrading.ui.components.isLargeText
import com.papertrading.ui.components.fitting
import androidx.compose.foundation.layout.heightIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.papertrading.data.FeedItem
import com.papertrading.domain.Account
import com.papertrading.domain.Quote
import com.papertrading.domain.TradeResult
import com.papertrading.domain.TradeSide
import com.papertrading.domain.Progression
import com.papertrading.ui.components.ConnectedToggleGroup
import com.papertrading.ui.components.RollingText
import com.papertrading.ui.components.TickerBadge
import com.papertrading.ui.theme.AppTheme
import com.papertrading.util.formatMoney
import com.papertrading.util.formatPercent

/**
 * A request to open the order ticket, optionally mirroring another trader's fill.
 *
 * @param portfolioFraction size the order at this share of the user's portfolio (copy trading).
 * @param source who is being copied, shown on the ticket.
 */
data class TicketRequest(
    val side: TradeSide,
    val portfolioFraction: Double? = null,
    val source: String? = null,
)

/** Mirror a league trade: same side, same share of portfolio. */
fun FeedItem.toTicketRequest(): TicketRequest = TicketRequest(
    side = trade.side,
    portfolioFraction = if (trade.portfolioValue > 0) trade.notional / trade.portfolioValue else null,
    source = "${profile.displayName} (#$rank)",
)

/** Market-order ticket presented as a modal bottom sheet. */
@Composable
fun TradeSheet(
    quote: Quote,
    account: Account,
    portfolioValue: Double,
    buyingPower: Double,
    maxBuyQuantity: Int,
    initialSide: TradeSide,
    initialQuantity: Int = 1,
    source: String? = null,
    onDismiss: () -> Unit,
    onSubmit: (TradeSide, Int) -> TradeResult,
    onFilled: (String) -> Unit,
) {
    // Skip the partially expanded state so the whole ticket is always visible.
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    var side by remember { mutableStateOf(initialSide) }
    var quantity by remember { mutableIntStateOf(initialQuantity.coerceAtLeast(1)) }
    var error by remember { mutableStateOf<String?>(null) }

    val owned = account.position(quote.symbol)?.quantity ?: 0
    val maxQty = when (side) {
        TradeSide.BUY -> maxBuyQuantity
        TradeSide.SELL -> owned
    }
    val total = quantity * quote.price
    val exposure = if (portfolioValue > 0) total / portfolioValue else 0.0
    val market = AppTheme.marketColors

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // At large text sizes the price moves under the title so "Buy TSLA" keeps its width.
            val stackHeader = isLargeText()
            Row(verticalAlignment = Alignment.CenterVertically) {
                TickerBadge(quote.symbol, quote.stock.sector, size = 44.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "${if (side == TradeSide.BUY) "Buy" else "Sell"} ${quote.symbol}",
                        style = MaterialTheme.typography.headlineSmall,
                        maxLines = 1,
                        softWrap = false,
                        autoSize = fitting(MaterialTheme.typography.headlineSmall, minScale = 0.6f),
                    )
                    Text(
                        source?.let { "Copying $it" } ?: "Market order · fills instantly",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (source != null) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (stackHeader) {
                        RollingText(quote.price.formatMoney(), style = MaterialTheme.typography.titleLarge)
                        Text("per share", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (!stackHeader) {
                    Column(horizontalAlignment = Alignment.End) {
                        RollingText(quote.price.formatMoney(), style = MaterialTheme.typography.titleLarge)
                        Text("per share", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            ConnectedToggleGroup(
                options = TradeSide.entries,
                selected = side,
                onSelect = {
                    side = it
                    error = null
                    quantity = quantity.coerceIn(1, maxOf(1, if (it == TradeSide.BUY) maxBuyQuantity else owned))
                },
                label = { if (it == TradeSide.BUY) "Buy" else "Sell" },
                modifier = Modifier.fillMaxWidth(),
            )

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                FilledTonalIconButton(onClick = { quantity = (quantity - 1).coerceAtLeast(1); error = null }, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Rounded.Remove, contentDescription = "Decrease quantity")
                }
                Column(Modifier.widthIn(min = 140.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(quantity.toString(), style = MaterialTheme.typography.displayMedium, textAlign = TextAlign.Center)
                    Text(if (quantity == 1) "share" else "shares", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FilledTonalIconButton(onClick = { quantity += 1; error = null }, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Rounded.Add, contentDescription = "Increase quantity")
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                listOf(10 to "10", 50 to "Half", 100 to "Max").forEach { (value, label) ->
                    SuggestionChip(
                        onClick = {
                            error = null
                            quantity = when (label) {
                                "10" -> 10
                                else -> maxOf(1, maxQty * value / 100)
                            }
                        },
                        label = { Text(label, maxLines = 1, softWrap = false) },
                    )
                }
            }

            HorizontalDivider()
            SummaryRow("Estimated ${if (side == TradeSide.BUY) "cost" else "proceeds"}", total.formatMoney(), emphasize = true)
            if (side == TradeSide.BUY) {
                SummaryRow("Buying power", buyingPower.formatMoney())
            } else {
                SummaryRow("Shares owned", owned.toString())
                account.position(quote.symbol)?.let { p ->
                    val pnl = (quote.price - p.averageCost) * quantity
                    SummaryRow("Realized P&L", pnl.formatMoney(showSign = true), valueColor = market.forChange(pnl))
                }
            }
            AnimatedVisibility(visible = side == TradeSide.BUY && exposure > 0.5) {
                Text(
                    "Large positions raise your risk score. Diversifying keeps it lower.",
                    style = MaterialTheme.typography.bodySmall,
                    color = market.risk,
                )
            }
            AnimatedVisibility(visible = error != null) {
                Text(error.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }

            Button(
                onClick = {
                    when (val result = onSubmit(side, quantity)) {
                        is TradeResult.Filled -> onFilled(
                            "${if (side == TradeSide.BUY) "Bought" else "Sold"} ${result.trade.quantity} ${quote.symbol} at ${result.trade.price.formatMoney()}",
                        )
                        is TradeResult.Rejected -> error = result.reason.message
                    }
                },
                // Orders need current prices: paused while offline.
                enabled = LocalOnline.current,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) {
                Text(
                    "${if (side == TradeSide.BUY) "Buy" else "Sell"} $quantity · ${total.formatMoney()}",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}

@Composable
private fun SummaryRow(label: String, value: String, emphasize: Boolean = false, valueColor: androidx.compose.ui.graphics.Color? = null) {
    val valueText = @Composable {
        Text(
            value,
            style = if (emphasize) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleSmall,
            fontWeight = if (emphasize) FontWeight.Black else FontWeight.SemiBold,
            color = valueColor ?: MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
        )
    }
    if (isLargeText()) {
        // Label above value, so neither has to break mid-word.
        Column(Modifier.fillMaxWidth()) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            valueText()
        }
    } else {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            valueText()
        }
    }
}
