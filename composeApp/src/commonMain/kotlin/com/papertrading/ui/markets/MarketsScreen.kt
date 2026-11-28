package com.papertrading.ui.markets

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.papertrading.AppGraph
import com.papertrading.PlatformBackHandler
import com.papertrading.domain.Account
import com.papertrading.domain.Quote
import com.papertrading.domain.Progression
import com.papertrading.domain.Sector
import com.papertrading.domain.Tier
import com.papertrading.ui.theme.color
import com.papertrading.ui.theme.containerColor
import com.papertrading.ui.components.ChangePill
import com.papertrading.ui.components.LiveDot
import com.papertrading.ui.components.ScreenInsets
import com.papertrading.ui.components.Sparkline
import com.papertrading.ui.components.TickerBadge
import com.papertrading.ui.theme.AppTheme
import com.papertrading.util.formatMoney

/**
 * Adaptive list–detail: side-by-side panes on medium/expanded widths, a single pane with
 * animated push/pop on compact widths.
 */
@Composable
fun MarketsScreen(
    graph: AppGraph,
    account: Account,
    selectedSymbol: String?,
    onSelect: (String?) -> Unit,
    ticketRequest: TicketRequest? = null,
    onTicketRequestConsumed: () -> Unit = {},
    onOpenTrader: (String) -> Unit = {},
) {
    val quotes by graph.market.quotes.collectAsState()

    val motion = MaterialTheme.motionScheme
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val twoPane = maxWidth >= 760.dp
        if (twoPane) {
            val listWidth = (maxWidth * 0.4f).coerceIn(340.dp, 440.dp)
            val detailSymbol = selectedSymbol ?: quotes.keys.firstOrNull()
            Row(Modifier.fillMaxSize()) {
                MarketList(
                    account = account,
                    quotes = quotes,
                    selectedSymbol = detailSymbol,
                    onSelect = onSelect,
                    modifier = Modifier.width(listWidth).fillMaxHeight(),
                )
                Box(Modifier.weight(1f).fillMaxHeight().padding(top = 8.dp, end = 8.dp, bottom = 8.dp)) {
                    AnimatedContent(
                        targetState = detailSymbol,
                        transitionSpec = { fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) },
                        label = "detail",
                    ) { symbol ->
                        val quote = symbol?.let { quotes[it] }
                        if (quote != null) {
                            StockDetail(
                                graph = graph,
                                quote = quote,
                                account = account,
                                onBack = null,
                                modifier = Modifier.clip(MaterialTheme.shapes.extraLarge),
                                ticketRequest = ticketRequest.takeIf { symbol == selectedSymbol },
                                onTicketRequestConsumed = onTicketRequestConsumed,
                                onOpenTrader = onOpenTrader,
                            )
                        }
                    }
                }
            }
        } else {
            PlatformBackHandler(enabled = selectedSymbol != null) { onSelect(null) }
            AnimatedContent(
                targetState = selectedSymbol,
                transitionSpec = {
                    val forward = targetState != null
                    val spec = motion.defaultSpatialSpec<androidx.compose.ui.unit.IntOffset>()
                    (slideInHorizontally(spec) { if (forward) it / 3 else -it / 3 } + fadeIn()) togetherWith
                        (slideOutHorizontally(spec) { if (forward) -it / 3 else it / 3 } + fadeOut())
                },
                label = "markets",
            ) { symbol ->
                val quote = symbol?.let { quotes[it] }
                if (quote == null) {
                    MarketList(account = account, quotes = quotes, selectedSymbol = null, onSelect = onSelect, modifier = Modifier.fillMaxSize())
                } else {
                    StockDetail(
                        graph = graph,
                        quote = quote,
                        account = account,
                        onBack = { onSelect(null) },
                        ticketRequest = ticketRequest,
                        onTicketRequestConsumed = onTicketRequestConsumed,
                        onOpenTrader = onOpenTrader,
                    )
                }
            }
        }
    }
}

@Composable
private fun MarketList(
    account: Account,
    quotes: Map<String, Quote>,
    selectedSymbol: String?,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var sector by rememberSaveable { mutableStateOf<Sector?>(null) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    val filtered = quotes.values
        .filter { sector == null || it.stock.sector == sector }
        .filter {
            query.isBlank() || it.symbol.contains(query.trim(), ignoreCase = true) ||
                it.stock.name.contains(query.trim(), ignoreCase = true)
        }
    val gainers = quotes.values.count { it.change >= 0 }
    val power = Progression.power(account)

    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = ScreenInsets,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("Markets") },
                subtitle = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LiveDot()
                        Spacer(Modifier.width(6.dp))
                        Text("Live · $gainers of ${quotes.size} up today")
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item(key = "search") {
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search symbols or companies") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = if (query.isNotEmpty()) {
                        { IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, contentDescription = "Clear") } }
                    } else {
                        null
                    },
                    singleLine = true,
                    shape = CircleShape,
                    colors = TextFieldDefaults.colors(
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        disabledIndicatorColor = Color.Transparent,
                    ),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            item(key = "sectors") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        FilterChip(selected = sector == null, onClick = { sector = null }, label = { Text("All") })
                    }
                    items(Sector.entries) { s ->
                        FilterChip(
                            selected = sector == s,
                            onClick = { sector = if (sector == s) null else s },
                            label = { Text(s.label) },
                        )
                    }
                }
            }
            if (filtered.isEmpty()) {
                item(key = "empty") {
                    Text(
                        "No stocks match “$query”.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp),
                    )
                }
            }
            items(filtered, key = { it.symbol }) { quote ->
                QuoteRow(
                    quote = quote,
                    lockedUntil = Progression.unlockTier(quote.stock).takeIf { !Progression.isUnlocked(quote.stock, power) },
                    selected = quote.symbol == selectedSymbol,
                    onClick = { onSelect(quote.symbol) },
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }
}

@Composable
private fun QuoteRow(quote: Quote, lockedUntil: Tier?, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val market = AppTheme.marketColors
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .clip(MaterialTheme.shapes.large)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            TickerBadge(quote.symbol, quote.stock.sector, modifier = Modifier.alpha(if (lockedUntil != null) 0.55f else 1f))
            if (lockedUntil != null) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(lockedUntil.containerColor(AppTheme.isDark)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Lock, contentDescription = "Locked", tint = lockedUntil.color(AppTheme.isDark), modifier = Modifier.size(12.dp))
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(quote.symbol, style = MaterialTheme.typography.titleMedium)
            Text(
                if (lockedUntil != null) "Unlocks at ${lockedUntil.label}" else quote.stock.name,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Sparkline(
            values = quote.history.takeLast(120),
            color = market.forChange(quote.change),
            modifier = Modifier.width(64.dp).height(32.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.width(92.dp)) {
            Text(quote.price.formatMoney(), style = MaterialTheme.typography.titleSmall, maxLines = 1)
            Spacer(Modifier.height(2.dp))
            ChangePill(quote.changePercent)
        }
    }
}
