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
import com.papertrading.domain.LeagueRules
import com.papertrading.domain.WeekOutcome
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

fun TradingPower.unlockedStocks(): Int = StockCatalog.stocks.count { Progression.isUnlocked(it, this) }

fun TradingPower.leverageLabel(): String =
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

/** What the next tier adds, e.g. "1.25× buying power · 35% positions · +4 stocks". */
fun nextUnlockSummary(current: TradingPower, next: TradingPower): String = buildList {
    if (next.leverage > current.leverage) add("${next.leverageLabel()} buying power")
    if (next.maxPositionFraction > current.maxPositionFraction) {
        add("${next.maxPositionFraction.formatPercent(0, showSign = false)} positions")
    }
    val newStocks = next.unlockedStocks() - current.unlockedStocks()
    if (newStocks > 0) add("+$newStocks stocks")
}.joinToString(" · ")

/** Celebrations and warnings raised by the game rules. */
@Composable
fun GameEventDialog(event: GameEvent, onDismiss: () -> Unit, onStartNewRun: () -> Unit) {
    val dark = AppTheme.isDark
    when (event) {
        is GameEvent.WeekFinished -> {
            val r = event.result
            val newLeague = r.newLeague
            AlertDialog(
                onDismissRequest = onDismiss,
                icon = {
                    MorphingBlob(
                        start = AppShapes.tier(newLeague),
                        end = AppShapes.tier(newLeague.next ?: Tier.LEGEND),
                        color = newLeague.containerColor(dark),
                        modifier = Modifier.size(96.dp),
                    ) { TierBadge(newLeague, size = 56.dp) }
                },
                title = {
                    Text(
                        when (r.outcome) {
                            WeekOutcome.PROMOTED -> "Promoted to the ${newLeague.leagueName}!"
                            WeekOutcome.DEMOTED -> "Moved down to the ${newLeague.leagueName}"
                            WeekOutcome.STAYED -> "You stayed in the ${newLeague.leagueName}"
                        },
                        textAlign = TextAlign.Center,
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            if (r.weeklyScore > 0) "You finished #${r.rank} of ${r.groupSize} last week with ${r.weeklyScore} points."
                            else "You didn't close ${LeagueRules.MIN_WEEKLY_TRADES} trades last week, so you weren't scored.",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        when (r.outcome) {
                            WeekOutcome.PROMOTED -> {
                                Text("Your trading power just grew:", style = MaterialTheme.typography.bodyLarge)
                                PerksList(event.power, Progression.powerFor(r.league))
                            }
                            WeekOutcome.DEMOTED -> {
                                Text("Your trading power is now:", style = MaterialTheme.typography.bodyLarge)
                                PerksList(event.power)
                            }
                            WeekOutcome.STAYED -> Text(
                                "A new week has started. Finish in the top ${LeagueRules.PROMOTED_PER_GROUP} to move up.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text("Let's trade") }
                },
            )
        }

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
