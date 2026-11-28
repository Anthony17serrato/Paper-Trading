package com.papertrading.ui.live

import com.papertrading.ui.components.AiBadge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.papertrading.AppGraph
import com.papertrading.data.FeedItem
import com.papertrading.data.LeaderboardEntry
import com.papertrading.data.LeaderboardRepository
import com.papertrading.data.StockCatalog
import com.papertrading.domain.Account
import com.papertrading.domain.Progression
import com.papertrading.domain.TradeSide
import com.papertrading.ui.components.ConnectedToggleGroup
import com.papertrading.ui.components.LiveDot
import com.papertrading.ui.components.ScreenInsets
import com.papertrading.ui.components.SectionCard
import com.papertrading.ui.components.SectionHeader
import com.papertrading.ui.components.TierChip
import com.papertrading.ui.components.TraderAvatar
import com.papertrading.util.formatPercent

/** Which slice of the league the live feed shows. */
enum class FeedScope(val label: String, val topN: Int) {
    TOP_3("Top 3", 3),
    TOP_10("Top 10", 10),
    EVERYONE("Everyone", Int.MAX_VALUE),
}

/**
 * Whether the user can mirror [item]: buys need the stock unlocked at their tier and an active run;
 * sells need a position in the symbol.
 */
fun canCopy(item: FeedItem, account: Account): Boolean {
    if (item.isCurrentUser) return false
    return when (item.trade.side) {
        TradeSide.BUY -> !account.busted && StockCatalog.bySymbol[item.trade.symbol]
            ?.let { Progression.isUnlocked(it, Progression.power(account)) } == true
        TradeSide.SELL -> account.position(item.trade.symbol) != null
    }
}

/**
 * Live, ranked trade feed: every fill in the league as it happens, stamped with the trader's rank.
 * Phones get a single column with hot symbols on top; wide windows get a side panel with the hot
 * symbols and the current top of the table.
 */
@Composable
fun LiveScreen(
    graph: AppGraph,
    account: Account,
    onOpenTrader: (String) -> Unit,
    onOpenStock: (String) -> Unit,
    onCopy: (FeedItem) -> Unit,
) {
    val feed by graph.leaderboard.feed.collectAsState()
    val entries by graph.leaderboard.entries.collectAsState()
    val now by rememberNow()
    var scope by rememberSaveable { mutableStateOf(FeedScope.TOP_10) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    val visible = feed.filter { it.rank <= scope.topN }
    val hotTopN = minOf(scope.topN, 10)
    val hot = LeaderboardRepository.hotSymbols(feed, topN = hotTopN).take(6)

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = ScreenInsets,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("Live trades") },
                subtitle = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LiveDot()
                        Spacer(Modifier.width(6.dp))
                        Text("Every fill in the league, ranked")
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val wide = maxWidth >= 840.dp
            Row(Modifier.fillMaxSize()) {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    item(key = "scope") {
                        ConnectedToggleGroup(
                            options = FeedScope.entries,
                            selected = scope,
                            onSelect = { scope = it },
                            label = { it.label },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                    }
                    if (!wide && hot.isNotEmpty()) {
                        item(key = "hot") {
                            Column(Modifier.padding(top = 8.dp)) {
                                SectionHeader("Hot with the top $hotTopN", Modifier.padding(horizontal = 16.dp))
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    items(hot, key = { it.symbol }) { h ->
                                        HotSymbolCard(
                                            hot = h,
                                            sector = StockCatalog.bySymbol.getValue(h.symbol).sector,
                                            topN = hotTopN,
                                            onClick = { onOpenStock(h.symbol) },
                                            modifier = Modifier.animateItem(),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    item(key = "feed-header") {
                        SectionHeader("Latest fills", Modifier.padding(horizontal = 16.dp))
                    }
                    if (visible.isEmpty()) {
                        item(key = "waiting") {
                            Column(
                                Modifier.fillMaxWidth().padding(32.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                LoadingIndicator()
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    "Waiting for the ${scope.label.lowercase()} to make a move…",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                    items(visible, key = { it.id }) { item ->
                        FeedRow(
                            item = item,
                            now = now,
                            onClick = { onOpenTrader(item.profile.id) },
                            onCopy = if (canCopy(item, account)) ({ onCopy(item) }) else null,
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
                if (wide) {
                    Column(
                        Modifier
                            .width(360.dp)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(end = 16.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        SectionCard(padding = 16.dp) {
                            Text("Hot with the top $hotTopN", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(12.dp))
                            if (hot.isEmpty()) {
                                Text(
                                    "No clear crowding yet.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            hot.chunked(2).forEach { row ->
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                                    row.forEach { h ->
                                        HotSymbolCard(
                                            hot = h,
                                            sector = StockCatalog.bySymbol.getValue(h.symbol).sector,
                                            topN = hotTopN,
                                            onClick = { onOpenStock(h.symbol) },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    if (row.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                        TopOfTableCard(entries.take(5), onOpenTrader)
                    }
                }
            }
        }
    }
}

@Composable
private fun TopOfTableCard(top: List<LeaderboardEntry>, onOpenTrader: (String) -> Unit) {
    SectionCard(padding = 16.dp) {
        Text("Top of the table", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        top.forEach { entry ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${entry.rank}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(24.dp))
                Box(Modifier.padding(end = 10.dp)) {
                    TraderAvatar(entry.profile.avatar, size = 36.dp)
                }
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(entry.profile.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                        if (entry.profile.isAi) {
                            Spacer(Modifier.width(4.dp))
                            AiBadge()
                        }
                    }
                    Text(
                        entry.totalReturn.formatPercent(1),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TierChip(entry.score.tier, provisional = entry.score.isProvisional)
                Spacer(Modifier.width(4.dp))
                androidx.compose.material3.TextButton(onClick = { onOpenTrader(entry.profile.id) }) { Text("View") }
            }
        }
    }
}
