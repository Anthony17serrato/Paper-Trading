package com.papertrading.ui.game

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.papertrading.data.GameEvent
import com.papertrading.data.StockCatalog
import com.papertrading.domain.Account
import com.papertrading.domain.Progression
import com.papertrading.domain.RiskRewardScore
import com.papertrading.domain.Tier
import com.papertrading.domain.TradingPower
import com.papertrading.ui.components.AppShapes
import com.papertrading.ui.components.MorphingBlob
import com.papertrading.ui.components.SectionCard
import com.papertrading.ui.components.TierBadge
import com.papertrading.ui.theme.AppTheme
import com.papertrading.ui.theme.color
import com.papertrading.ui.theme.containerColor
import com.papertrading.util.formatDecimal
import com.papertrading.util.formatMoney
import com.papertrading.util.formatPercent

private fun TradingPower.unlockedStocks(): Int = StockCatalog.stocks.count { Progression.isUnlocked(it, this) }

private fun TradingPower.leverageLabel(): String =
    if (leverage % 1.0 == 0.0) "${leverage.formatDecimal(0)}×" else "${leverage.formatDecimal(2).trimEnd('0')}×"

/** One perk line: icon, title, value; highlighted when it improved versus [previous]. */
@Composable
private fun Perk(icon: ImageVector, title: String, value: String, improved: Boolean) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (improved) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(
            value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = if (improved) MaterialTheme.colorScheme.tertiary else Color.Unspecified,
        )
    }
}

/** The three levers of trading power. Lines that improved over [previous] are highlighted. */
@Composable
fun PerksList(power: TradingPower, previous: TradingPower? = null) {
    Column {
        Perk(
            Icons.Rounded.AccountBalance,
            "Buying power",
            power.leverageLabel() + " equity",
            previous != null && power.leverage > previous.leverage,
        )
        Perk(
            Icons.Rounded.PieChart,
            "Max single position",
            power.maxPositionFraction.formatPercent(0, showSign = false),
            previous != null && power.maxPositionFraction > previous.maxPositionFraction,
        )
        Perk(
            Icons.Rounded.LockOpen,
            "Tradable stocks",
            "${power.unlockedStocks()} of ${StockCatalog.stocks.size}",
            previous != null && power.unlockedStocks() > previous.unlockedStocks(),
        )
    }
}

/**
 * Current trading power and what the next rank unlocks, with progress towards it. Unlocks are
 * earned with the run's peak tier; progress tracks the live rating.
 */
@Composable
fun TradingPowerCard(account: Account, score: RiskRewardScore?, buyingPower: Double, modifier: Modifier = Modifier) {
    val dark = AppTheme.isDark
    val power = Progression.power(account)
    val next = account.peakTier.next
    SectionCard(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Trading power", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Unlocked at ${account.peakTier.label} · Run #${account.runNumber}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(buyingPower.formatMoney(0), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
                Text("available to buy", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(8.dp))
        PerksList(power)
        if (next != null) {
            val nextPower = Progression.powerFor(next)
            val rating = score?.rating ?: 0
            val progress = ((rating - account.peakTier.minRating).toFloat() / (next.minRating - account.peakTier.minRating)).coerceIn(0f, 1f)
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TierBadge(next, size = 32.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Next: ${next.label} at ${next.minRating}", style = MaterialTheme.typography.titleSmall)
                    val gains = buildList {
                        if (nextPower.leverage > power.leverage) add("${nextPower.leverageLabel()} buying power")
                        if (nextPower.maxPositionFraction > power.maxPositionFraction) {
                            add("${nextPower.maxPositionFraction.formatPercent(0, showSign = false)} positions")
                        }
                        val newStocks = nextPower.unlockedStocks() - power.unlockedStocks()
                        if (newStocks > 0) add("+$newStocks stocks")
                    }
                    Text(
                        gains.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    if (rating >= next.minRating) "Ready" else "${next.minRating - rating} pts",
                    style = MaterialTheme.typography.labelLarge,
                    color = next.color(dark),
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(Modifier.height(8.dp))
            LinearWavyProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth(),
                color = next.color(dark),
                trackColor = next.containerColor(dark),
            )
            if (score?.isProvisional == true) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Finish placement (${score.stats.closedTrades}/10 closed trades) to start climbing.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Spacer(Modifier.height(8.dp))
            Text("Maximum trading power unlocked.", style = MaterialTheme.typography.titleSmall, color = Tier.LEGEND.color(dark))
        }
    }
}

/** Celebrations and warnings raised by the game rules. */
@Composable
fun GameEventDialog(event: GameEvent, onDismiss: () -> Unit, onStartNewRun: () -> Unit) {
    val dark = AppTheme.isDark
    when (event) {
        is GameEvent.Promotion -> AlertDialog(
            onDismissRequest = onDismiss,
            icon = {
                MorphingBlob(
                    start = AppShapes.tier(event.tier),
                    end = AppShapes.tier(event.tier.next ?: Tier.LEGEND),
                    color = event.tier.containerColor(dark),
                    modifier = Modifier.size(96.dp),
                ) { TierBadge(event.tier, size = 56.dp) }
            },
            title = { Text("Promoted to ${event.tier.label}!", textAlign = TextAlign.Center) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Your trading power just grew:", style = MaterialTheme.typography.bodyLarge)
                    val previous = Tier.entries.getOrNull(event.tier.ordinal - 1)?.let(Progression::powerFor)
                    PerksList(event.power, previous)
                }
            },
            confirmButton = {
                Button(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text("Let's trade") }
            },
        )

        is GameEvent.MarginCall -> AlertDialog(
            onDismissRequest = onDismiss,
            icon = { Icon(Icons.Rounded.Warning, contentDescription = null, tint = AppTheme.marketColors.risk) },
            title = { Text("Margin call") },
            text = {
                Text(
                    "Your leveraged positions fell too far, so we sold " +
                        event.sold.joinToString { "${it.quantity} ${it.symbol}" } +
                        " to bring you back within your buying power.",
                )
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text("Understood") } },
        )

        is GameEvent.Busted -> AlertDialog(
            onDismissRequest = onDismiss,
            icon = { Icon(Icons.Rounded.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Run #${event.runNumber} is over") },
            text = {
                Text(
                    "Your equity fell to ${event.finalEquity.formatMoney()}, below " +
                        "${Progression.BUST_FRACTION.formatPercent(0, showSign = false)} of your starting balance. " +
                        "Start a new run to get back in the game. This one stays in your career history.",
                )
            },
            confirmButton = {
                Button(onClick = { onStartNewRun(); onDismiss() }, shapes = ButtonDefaults.shapes()) { Text("Start a new run") }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Later") } },
        )
    }
}
