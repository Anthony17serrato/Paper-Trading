package com.papertrading.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.papertrading.AppGraph
import com.papertrading.data.LeaderboardEntry
import com.papertrading.domain.Account
import com.papertrading.domain.Progression
import com.papertrading.domain.Quote
import com.papertrading.domain.ScoreEngine
import com.papertrading.ui.components.ChangePill
import com.papertrading.ui.components.LineChart
import com.papertrading.ui.components.RollingText
import com.papertrading.ui.components.ScreenInsets
import com.papertrading.ui.components.SectionCard
import com.papertrading.ui.components.SectionHeader
import com.papertrading.ui.components.TickerBadge
import com.papertrading.ui.components.TierBadge
import com.papertrading.ui.components.TraderAvatar
import com.papertrading.ui.game.leverageLabel
import com.papertrading.ui.game.nextUnlockSummary
import com.papertrading.ui.game.unlockedStocks
import com.papertrading.ui.theme.AppTheme
import com.papertrading.ui.theme.color
import com.papertrading.util.formatMoney
import com.papertrading.util.formatPercent

/**
 * Home answers one question: how am I doing? Three cards: money, rank (and the power it unlocks),
 * and holdings. Everything else lives one tap away.
 */
@Composable
fun HomeScreen(
    graph: AppGraph,
    account: Account,
    onOpenProfile: () -> Unit,
    onOpenStock: (String) -> Unit,
    onOpenLeague: () -> Unit,
    onStartTrading: () -> Unit,
) {
    val quotes by graph.market.quotes.collectAsState()
    val entries by graph.leaderboard.entries.collectAsState()
    val me = entries.firstOrNull { it.isCurrentUser }
    val prices = quotes.mapValues { it.value.price }
    val equity = account.equity(prices)
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = ScreenInsets,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("Hi, ${account.profile.displayName.substringBefore(' ')}") },
                subtitle = { Text("Run #${account.runNumber}") },
                actions = {
                    IconButton(onClick = onOpenProfile, modifier = Modifier.padding(end = 8.dp)) {
                        TraderAvatar(account.profile.avatar, size = 40.dp)
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Adaptive(minSize = 360.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalItemSpacing = 16.dp,
        ) {
            if (account.busted) {
                item(key = "busted", span = StaggeredGridItemSpan.FullLine) {
                    SectionCard(color = MaterialTheme.colorScheme.errorContainer) {
                        Text("Run #${account.runNumber} is over", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onErrorContainer)
                        Text(
                            "Your equity fell below ${Progression.BUST_FRACTION.formatPercent(0, showSign = false)} of the starting balance.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { graph.trading.startNewRun() }, shapes = ButtonDefaults.shapes()) {
                            Text("Start run #${account.runNumber + 1}")
                        }
                    }
                }
            }
            item(key = "money", span = StaggeredGridItemSpan.FullLine) { MoneyCard(account, equity, Progression.buyingPower(account, prices)) }
            item(key = "rank") { RankCard(account, me, entries.size, onOpenLeague) }
            item(key = "holdings") { HoldingsCard(account, quotes, onOpenStock, onStartTrading) }
        }
    }
}

@Composable
private fun MoneyCard(account: Account, equity: Double, buyingPower: Double) {
    var scrubIndex by remember { mutableStateOf<Int?>(null) }
    val curve = remember(account.equityHistory, equity) {
        val points = account.equityHistory.map { it.equity } + equity
        if (points.size < 2) listOf(account.startingBalance, equity) else points
    }
    val shown = scrubIndex?.let { curve.getOrNull(it) } ?: equity
    val change = shown / account.startingBalance - 1
    val onContainer = MaterialTheme.colorScheme.onPrimaryContainer

    SectionCard(color = MaterialTheme.colorScheme.primaryContainer, padding = 24.dp) {
        RollingText(shown.formatMoney(), style = MaterialTheme.typography.displayMedium, color = onContainer)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            ChangePill(change, large = true)
            Spacer(Modifier.width(10.dp))
            Text(
                "${(shown - account.startingBalance).formatMoney(showSign = true)} this run",
                style = MaterialTheme.typography.titleSmall,
                color = onContainer,
            )
        }
        Spacer(Modifier.height(16.dp))
        LineChart(
            values = curve,
            color = AppTheme.marketColors.forChange(curve.last() - account.startingBalance),
            baseline = account.startingBalance,
            onScrub = { scrubIndex = it },
            modifier = Modifier.fillMaxWidth().height(160.dp),
        )
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Buying power", style = MaterialTheme.typography.bodyLarge, color = onContainer, modifier = Modifier.weight(1f))
            Text(buyingPower.formatMoney(0), style = MaterialTheme.typography.titleMedium, color = onContainer, fontWeight = FontWeight.Bold)
        }
    }
}

/** Rank and the trading power it unlocks, with progress to the next unlock. */
@Composable
private fun RankCard(account: Account, me: LeaderboardEntry?, totalTraders: Int, onClick: () -> Unit) {
    val dark = AppTheme.isDark
    val power = Progression.power(account)
    val next = account.peakTier.next
    val score = me?.score
    SectionCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TierBadge(account.peakTier, size = 56.dp)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (me != null) "#${me.rank} of $totalTraders" else "Ranking…",
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text(
                    "${account.peakTier.label} · ${score?.rating ?: "—"} rating",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            "${power.leverageLabel()} buying power · ${power.maxPositionFraction.formatPercent(0, showSign = false)} max position · ${power.unlockedStocks()} stocks",
            style = MaterialTheme.typography.labelLarge,
        )
        if (next != null) {
            val rating = score?.rating ?: 0
            val progress = when {
                score?.isProvisional == true -> score.stats.closedTrades / ScoreEngine.PLACEMENT_TRADES.toFloat()
                else -> ((rating - account.peakTier.minRating).toFloat() / (next.minRating - account.peakTier.minRating)).coerceIn(0f, 1f)
            }
            Spacer(Modifier.height(12.dp))
            LinearWavyProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(), color = next.color(dark))
            Spacer(Modifier.height(8.dp))
            Text(
                if (score?.isProvisional == true) {
                    "Close ${ScoreEngine.PLACEMENT_TRADES - score.stats.closedTrades} more trades to get ranked"
                } else {
                    "${(next.minRating - rating).coerceAtLeast(0)} pts to ${next.label}: ${nextUnlockSummary(power, Progression.powerFor(next))}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HoldingsCard(
    account: Account,
    quotes: Map<String, Quote>,
    onOpenStock: (String) -> Unit,
    onStartTrading: () -> Unit,
) {
    SectionCard(padding = 16.dp) {
        SectionHeader("Holdings", Modifier.padding(horizontal = 4.dp))
        if (account.positions.isEmpty()) {
            Text(
                "You don't own anything yet. Every run starts with ${Progression.STARTING_BALANCE.formatMoney(0)} in cash.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(12.dp))
            FilledTonalButton(onClick = onStartTrading, shapes = ButtonDefaults.shapes(), modifier = Modifier.padding(horizontal = 4.dp)) {
                Text("Start trading")
            }
            return@SectionCard
        }
        account.positions.sortedByDescending { p -> p.quantity * (quotes[p.symbol]?.price ?: p.averageCost) }.forEach { position ->
            val quote = quotes[position.symbol] ?: return@forEach
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.large)
                    .clickable { onOpenStock(position.symbol) }
                    .padding(horizontal = 4.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TickerBadge(position.symbol, quote.stock.sector, size = 44.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(position.symbol, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${position.quantity} shares",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text((position.quantity * quote.price).formatMoney(), style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.size(2.dp))
                    ChangePill(quote.price / position.averageCost - 1)
                }
            }
        }
    }
}
