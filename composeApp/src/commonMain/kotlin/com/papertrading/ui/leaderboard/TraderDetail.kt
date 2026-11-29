package com.papertrading.ui.leaderboard

import com.papertrading.ui.components.isLargeText
import androidx.compose.foundation.layout.FlowRow
import com.papertrading.ui.components.AiBadge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.papertrading.data.LeaderboardEntry
import com.papertrading.domain.RiskRewardScore
import com.papertrading.domain.ScoreEngine
import com.papertrading.domain.TradeSide
import com.papertrading.ui.components.AppShapes
import com.papertrading.ui.components.LineChart
import com.papertrading.ui.components.MorphingBlob
import com.papertrading.ui.components.RatingDial
import com.papertrading.ui.components.ScoreMeter
import com.papertrading.ui.components.ScreenInsets
import com.papertrading.ui.components.SectionCard
import com.papertrading.ui.components.StatTile
import com.papertrading.ui.components.TierChip
import com.papertrading.ui.components.avatarColor
import com.papertrading.ui.theme.AppTheme
import com.papertrading.util.formatDecimal
import com.papertrading.util.formatMoney
import com.papertrading.util.formatPercent
import com.papertrading.util.formatRelativeTime

@Composable
fun TraderDetail(
    entry: LeaderboardEntry,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val market = AppTheme.marketColors
    val profile = entry.profile
    Scaffold(
        modifier = modifier,
        contentWindowInsets = if (onBack == null) WindowInsets(0) else ScreenInsets,
        topBar = {
            TopAppBar(
                title = { Text(entry.league.leagueName) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                    }
                },
                windowInsets = if (onBack == null) WindowInsets(0) else ScreenInsets,
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "header") {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    MorphingBlob(
                        start = AppShapes.avatar(profile.avatar.shape),
                        end = AppShapes.tier(entry.league),
                        color = avatarColor(profile.avatar.hue),
                        modifier = Modifier.size(120.dp),
                        periodMillis = 3_200,
                    ) { Text(profile.avatar.emoji, fontSize = 52.sp) }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        if (entry.isCurrentUser) "${profile.displayName} (you)" else profile.displayName,
                        style = MaterialTheme.typography.headlineMedium,
                        textAlign = TextAlign.Center,
                    )
                    Text("@${profile.handle}", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (profile.bio.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(profile.bio, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                    }
                    if (profile.isAi) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "AI trader. Fills the league until real users arrive; retired if it outranks real users.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    // Wraps onto a second line instead of squeezing "Joined 3mo ago" into a column.
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (profile.isAi) AiBadge()
                        TierChip(entry.league)
                        RiskChip(entry.score)
                        Text(
                            "Joined ${formatRelativeTime(profile.createdAt)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
            item(key = "weekly") { WeeklyCard(entry) }
            item(key = "score") { ScoreBreakdownCard(entry.score) }
            item(key = "stats") { StatsGrid(entry) }
            item(key = "equity") {
                SectionCard {
                    Text("Equity curve", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${entry.equity.formatMoney()} · ${entry.totalReturn.formatPercent()} since start",
                        style = MaterialTheme.typography.bodyMedium,
                        color = market.forChange(entry.totalReturn),
                    )
                    Spacer(Modifier.height(12.dp))
                    val curve = if (entry.equityCurve.size < 2) listOf(entry.startingBalance) + entry.equityCurve else entry.equityCurve
                    LineChart(
                        values = curve,
                        color = market.forChange(entry.totalReturn),
                        baseline = entry.startingBalance,
                        modifier = Modifier.fillMaxWidth().height(180.dp),
                    )
                }
            }
            if (entry.positions.isNotEmpty()) {
                item(key = "holdings") {
                    SectionCard {
                        Text("Holding now", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(8.dp))
                        entry.positions.forEach { p ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(p.symbol, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                Text(
                                    "${p.quantity} sh · avg ${p.averageCost.formatMoney()}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            item(key = "trades") {
                SectionCard {
                    Text("Recent trades", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    val recent = entry.trades.takeLast(10).asReversed()
                    if (recent.isEmpty()) {
                        Text(
                            "No trades yet.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    recent.forEach { trade ->
                        val buy = trade.side == TradeSide.BUY
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "${if (buy) "Bought" else "Sold"} ${trade.quantity} ${trade.symbol}",
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    "@ ${trade.price.formatMoney()} · ${formatRelativeTime(trade.timestamp)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (buy) {
                                Text(trade.notional.formatMoney(), style = MaterialTheme.typography.labelLarge)
                            } else {
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        trade.realizedPnl.formatMoney(showSign = true),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = market.forChange(trade.realizedPnl),
                                        fontWeight = FontWeight.Bold,
                                    )
                                    trade.tradeReturn?.let {
                                        Text(it.formatPercent(), style = MaterialTheme.typography.labelSmall, color = market.forChange(it))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RiskChip(score: RiskRewardScore) {
    val market = AppTheme.marketColors
    Surface(shape = CircleShape, color = market.riskContainer, contentColor = market.risk) {
        Text(
            score.riskProfile.label,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** Rating dial plus the three component meters that produce it. */
@Composable
fun ScoreBreakdownCard(score: RiskRewardScore, modifier: Modifier = Modifier) {
    val market = AppTheme.marketColors
    SectionCard(modifier) {
        Text("Risk / reward score", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            RatingDial(score)
        }
        Text(
            "${score.rewardToRisk.formatDecimal(2)}× reward per unit of risk",
            style = MaterialTheme.typography.titleSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        if (score.isProvisional) {
            Text(
                "Placement – rating firms up after ${ScoreEngine.PLACEMENT_TRADES} closed trades (${score.stats.closedTrades} so far).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            ScoreMeter("Reward", score.reward, market.gain, caption = "Return, win rate and profit factor")
            ScoreMeter("Risk", score.risk, market.risk, caption = "Drawdown, position sizing and loss dispersion")
            ScoreMeter("Consistency", score.consistency, MaterialTheme.colorScheme.tertiary, caption = "Statistical quality of the edge (SQN)")
        }
    }
}

@Composable
private fun StatsGrid(entry: LeaderboardEntry) {
    val market = AppTheme.marketColors
    val s = entry.score.stats
    val tiles = listOf(
        Triple("Return", s.totalReturn.formatPercent(), market.forChange(s.totalReturn)),
        Triple("Max drawdown", s.maxDrawdown.formatPercent(showSign = false), market.risk),
        Triple("Win rate", s.winRate.formatPercent(0, showSign = false), null),
        Triple("Closed trades", s.closedTrades.toString(), null),
    )
    SectionCard {
        Text("Track record", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // One tile per row at large text sizes, so labels like "Max drawdown" stay whole.
            val perRow = if (isLargeText()) 1 else 2
            tiles.chunked(perRow).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (label, value, color) ->
                        StatTile(label, value, Modifier.weight(1f), valueColor = color ?: MaterialTheme.colorScheme.onSurface)
                    }
                    if (row.size < perRow) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/** This week's league standing for a trader. */
@Composable
private fun WeeklyCard(entry: LeaderboardEntry) {
    val market = AppTheme.marketColors
    SectionCard {
        Text("This week", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(10.dp))
        val tiles: List<@Composable (Modifier) -> Unit> = listOf(
            { m -> StatTile("Weekly score", if (entry.weekly.eligible) entry.weekly.points.toString() else "—", m) },
            { m -> StatTile("Return", entry.weekly.weeklyReturn.formatPercent(1), m, valueColor = market.forChange(entry.weekly.weeklyReturn)) },
            { m -> StatTile("Closed trades", entry.weekly.closedTrades.toString(), m) },
        )
        // Three across normally; stacked at large text sizes.
        if (isLargeText()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { tiles.forEach { it(Modifier.fillMaxWidth()) } }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { tiles.forEach { it(Modifier.weight(1f)) } }
        }
    }
}
