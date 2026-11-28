package com.papertrading.ui.portfolio

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.papertrading.data.FeedItem
import com.papertrading.data.LeaderboardEntry
import com.papertrading.domain.Account
import com.papertrading.domain.Quote
import com.papertrading.domain.Progression
import com.papertrading.domain.ScoreEngine
import com.papertrading.ui.game.TradingPowerCard
import com.papertrading.domain.Trade
import com.papertrading.domain.TradeSide
import com.papertrading.ui.components.ChangePill
import com.papertrading.ui.components.LineChart
import com.papertrading.ui.components.LiveDot
import com.papertrading.ui.live.FeedRow
import com.papertrading.ui.live.canCopy
import com.papertrading.ui.live.rememberNow
import com.papertrading.ui.components.MorphingBlob
import com.papertrading.ui.components.RollingText
import com.papertrading.ui.components.ScoreMeter
import com.papertrading.ui.components.ScreenInsets
import com.papertrading.ui.components.SectionCard
import com.papertrading.ui.components.SectionHeader
import com.papertrading.ui.components.StatTile
import com.papertrading.ui.components.TickerBadge
import com.papertrading.ui.components.TierBadge
import com.papertrading.ui.components.TraderAvatar
import com.papertrading.ui.theme.AppTheme
import com.papertrading.ui.theme.color
import com.papertrading.util.formatCompactMoney
import com.papertrading.util.formatMoney
import com.papertrading.util.formatPercent
import com.papertrading.util.formatRelativeTime

@Composable
fun PortfolioScreen(
    graph: AppGraph,
    account: Account,
    onOpenStock: (String) -> Unit,
    onOpenLeaderboard: () -> Unit,
    onExploreMarkets: () -> Unit,
    onOpenLive: () -> Unit,
    onOpenTrader: (String) -> Unit,
    onCopy: (FeedItem) -> Unit,
) {
    val quotes by graph.market.quotes.collectAsState()
    val entries by graph.leaderboard.entries.collectAsState()
    val me = entries.firstOrNull { it.isCurrentUser }
    val feed by graph.leaderboard.feed.collectAsState()
    val now by rememberNow()
    val prices = quotes.mapValues { it.value.price }
    val equity = account.equity(prices)
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = ScreenInsets,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("Hi, ${account.profile.displayName.substringBefore(' ')}") },
                subtitle = { Text("Run #${account.runNumber} · simulated market, live prices") },
                actions = {
                    TraderAvatar(account.profile.avatar, size = 40.dp, modifier = Modifier.padding(end = 12.dp))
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
                        Text(
                            "Run #${account.runNumber} is over",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Text(
                            "Your equity fell below ${Progression.BUST_FRACTION.formatPercent(0, showSign = false)} of the starting balance. Start a new run from your profile, or here.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { graph.trading.startNewRun() }, shapes = ButtonDefaults.shapes()) { Text("Start run #${account.runNumber + 1}") }
                    }
                }
            }
            item(key = "equity", span = StaggeredGridItemSpan.FullLine) {
                EquityCard(account, equity)
            }
            item(key = "rank") {
                RankCard(me, totalTraders = entries.size, onClick = onOpenLeaderboard)
            }
            item(key = "power") {
                TradingPowerCard(account, me?.score, Progression.buyingPower(account, prices))
            }
            item(key = "live") {
                LiveFromTopCard(
                    items = feed.filter { it.rank <= 10 && !it.isCurrentUser }.take(4),
                    now = now,
                    account = account,
                    onOpenLive = onOpenLive,
                    onOpenTrader = onOpenTrader,
                    onCopy = onCopy,
                )
            }
            item(key = "holdings") {
                HoldingsCard(account, quotes, onOpenStock, onExploreMarkets)
            }
            item(key = "activity") {
                ActivityCard(account.trades)
            }
        }
    }
}

@Composable
private fun EquityCard(account: Account, equity: Double) {
    val market = AppTheme.marketColors
    var scrubIndex by remember { mutableStateOf<Int?>(null) }
    val curve = remember(account.equityHistory, equity) {
        val points = account.equityHistory.map { it.equity } + equity
        if (points.size < 2) listOf(account.startingBalance, equity) else points
    }
    val shown = scrubIndex?.let { curve.getOrNull(it) } ?: equity
    val change = shown / account.startingBalance - 1
    val pnl = shown - account.startingBalance
    val invested = equity - account.cash

    SectionCard(color = MaterialTheme.colorScheme.primaryContainer, padding = 24.dp) {
        Text(
            if (scrubIndex == null) "Total equity" else "Equity at point",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f),
        )
        RollingText(
            text = shown.formatMoney(),
            style = MaterialTheme.typography.displayMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            ChangePill(change, large = true)
            Spacer(Modifier.width(10.dp))
            Text(
                "${pnl.formatMoney(showSign = true)} all time",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
        Spacer(Modifier.height(16.dp))
        LineChart(
            values = curve,
            color = market.forChange(curve.last() - account.startingBalance),
            baseline = account.startingBalance,
            onScrub = { scrubIndex = it },
            modifier = Modifier.fillMaxWidth().height(180.dp),
        )
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (account.cash >= 0) {
                StatTile("Cash", account.cash.formatCompactMoney(), Modifier.weight(1f))
            } else {
                StatTile("Borrowed", (-account.cash).formatCompactMoney(), Modifier.weight(1f), valueColor = AppTheme.marketColors.risk)
            }
            StatTile("Invested", invested.formatCompactMoney(), Modifier.weight(1f))
            StatTile("Positions", account.positions.size.toString(), Modifier.weight(1f))
        }
    }
}

@Composable
private fun RankCard(me: LeaderboardEntry?, totalTraders: Int, onClick: () -> Unit) {
    val market = AppTheme.marketColors
    SectionCard(onClick = onClick) {
        if (me == null) {
            Text("Calculating your rank…", style = MaterialTheme.typography.titleMedium)
            return@SectionCard
        }
        val score = me.score
        Row(verticalAlignment = Alignment.CenterVertically) {
            TierBadge(score.tier, size = 64.dp)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text("League rank", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("#${me.rank}", style = MaterialTheme.typography.displaySmall)
                    Text(
                        " of $totalTraders",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(score.rating.toString(), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
                Text("rating", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(16.dp))
        val next = score.tier.next
        val progressLabel = when {
            score.isProvisional -> "Placement: ${score.stats.closedTrades}/${ScoreEngine.PLACEMENT_TRADES} closed trades"
            next == null -> "Top tier reached"
            else -> "${next.minRating - score.rating} pts to ${next.label}"
        }
        Text(progressLabel, style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(6.dp))
        LinearWavyProgressIndicator(
            progress = {
                if (score.isProvisional) score.stats.closedTrades / ScoreEngine.PLACEMENT_TRADES.toFloat() else score.tierProgress
            },
            modifier = Modifier.fillMaxWidth(),
            color = score.tier.color(AppTheme.isDark),
        )
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ScoreMeter("Reward", score.reward, market.gain, Modifier.weight(1f))
            ScoreMeter("Risk", score.risk, market.risk, Modifier.weight(1f))
        }
    }
}

@Composable
private fun HoldingsCard(
    account: Account,
    quotes: Map<String, Quote>,
    onOpenStock: (String) -> Unit,
    onExploreMarkets: () -> Unit,
) {
    SectionCard(padding = 16.dp) {
        SectionHeader("Holdings", Modifier.padding(horizontal = 4.dp))
        if (account.positions.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                MorphingBlob(
                    start = MaterialShapes.Cookie9Sided,
                    end = MaterialShapes.Clover4Leaf,
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.size(96.dp),
                ) { Text("📈", style = MaterialTheme.typography.headlineMedium) }
                Spacer(Modifier.height(12.dp))
                Text("No positions yet", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Buy your first stock to start building a track record.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                FilledTonalButton(onClick = onExploreMarkets, shapes = ButtonDefaults.shapes()) {
                    Text("Explore markets")
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            }
            return@SectionCard
        }
        account.positions.sortedByDescending { p -> p.quantity * (quotes[p.symbol]?.price ?: p.averageCost) }.forEach { position ->
            val quote = quotes[position.symbol] ?: return@forEach
            val value = position.quantity * quote.price
            val unrealized = quote.price / position.averageCost - 1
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
                        "${position.quantity} sh · avg ${position.averageCost.formatMoney()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(value.formatMoney(), style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(2.dp))
                    ChangePill(unrealized)
                }
            }
        }
    }
}

@Composable
private fun ActivityCard(trades: List<Trade>) {
    val market = AppTheme.marketColors
    SectionCard(padding = 16.dp) {
        SectionHeader("Recent activity", Modifier.padding(horizontal = 4.dp))
        if (trades.isEmpty()) {
            Text(
                "Your trades will appear here.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(4.dp),
            )
            return@SectionCard
        }
        trades.takeLast(8).asReversed().forEach { trade ->
            val buy = trade.side == TradeSide.BUY
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(36.dp).clip(CircleShape).background(
                        if (buy) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.tertiaryContainer,
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (buy) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward,
                        contentDescription = if (buy) "Buy" else "Sell",
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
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
                            style = MaterialTheme.typography.labelLarge,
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

@Composable
private fun LiveFromTopCard(
    items: List<FeedItem>,
    now: Long,
    account: Account,
    onOpenLive: () -> Unit,
    onOpenTrader: (String) -> Unit,
    onCopy: (FeedItem) -> Unit,
) {
    SectionCard(padding = 12.dp) {
        Row(Modifier.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            LiveDot()
            Spacer(Modifier.width(8.dp))
            Text("Live from the top 10", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = onOpenLive) { Text("See all") }
        }
        if (items.isEmpty()) {
            Text(
                "Waiting for the leaders to trade…",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(8.dp),
            )
        }
        items.forEach { item ->
            FeedRow(
                item = item,
                now = now,
                onClick = { onOpenTrader(item.profile.id) },
                onCopy = if (canCopy(item, account)) ({ onCopy(item) }) else null,
            )
        }
    }
}
