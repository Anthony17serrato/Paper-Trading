package com.papertrading.ui.markets

import androidx.compose.animation.AnimatedContent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import com.papertrading.data.market.SymbolMatch
import com.papertrading.data.MarketStatus
import kotlinx.coroutines.delay
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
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
                    graph = graph,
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
                        if (quote == null && symbol != null) {
                            LoadingStock(symbol, onBack = { onSelect(null) })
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
                if (symbol == null) {
                    MarketList(graph = graph, account = account, quotes = quotes, selectedSymbol = null, onSelect = onSelect, modifier = Modifier.fillMaxSize())
                } else if (quote == null) {
                    LoadingStock(symbol, onBack = { onSelect(null) })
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
    graph: AppGraph,
    account: Account,
    quotes: Map<String, Quote>,
    selectedSymbol: String?,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<SymbolMatch>?>(null) }
    val status by graph.market.status.collectAsState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val power = Progression.power(account)
    val searching = query.isNotBlank()

    LaunchedEffect(query) {
        results = null
        if (query.isNotBlank()) {
            delay(250) // Debounce typing.
            results = graph.market.search(query)
        }
    }

    val gainers = quotes.values.count { it.change >= 0 }
    val subtitle = when (val st = status) {
        MarketStatus.Simulated -> "Simulated prices"
        MarketStatus.Connecting -> "Connecting to live market data…"
        is MarketStatus.Live -> if (st.marketOpen) "Live · $gainers of ${quotes.size} up today" else "Market closed · last prices"
        is MarketStatus.Error -> st.message
    }

    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = ScreenInsets,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("Trade") },
                subtitle = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (status is MarketStatus.Live || status == MarketStatus.Simulated) {
                            LiveDot()
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                    placeholder = { Text("Search stocks, e.g. NVIDIA", maxLines = 1) },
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
            if (searching) {
                val found = results
                when {
                    found == null -> item(key = "searching") {
                        Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center) { LoadingIndicator() }
                    }
                    found.isEmpty() -> item(key = "no-results") {
                        Text(
                            if (status == MarketStatus.Simulated) {
                                "No match for “$query” in the simulated market. Connect live market data in Profile to search every US stock."
                            } else {
                                "No US stocks match “$query”."
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                    else -> items(found, key = { "r-" + it.symbol }) { match ->
                        val quote = quotes[match.symbol]
                        if (quote != null) {
                            QuoteRow(
                                quote = quote,
                                lockedUntil = Progression.unlockTier(quote.stock).takeIf { !Progression.isUnlocked(quote.stock, power) },
                                selected = quote.symbol == selectedSymbol,
                                onClick = { onSelect(quote.symbol) },
                            )
                        } else {
                            SearchResultRow(match) {
                                graph.market.track(match.symbol, match.name)
                                onSelect(match.symbol)
                            }
                        }
                    }
                }
            } else {
                if (quotes.isEmpty()) {
                    item(key = "loading") {
                        Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            LoadingIndicator()
                            Spacer(Modifier.height(12.dp))
                            Text("Loading market data…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                items(quotes.values.toList(), key = { it.symbol }) { quote ->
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
}

/** A search hit that isn't in the market yet; tapping adds it and opens it. */
@Composable
private fun SearchResultRow(match: SymbolMatch, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TickerBadge(match.symbol, Sector.OTHER)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(match.symbol, style = MaterialTheme.typography.titleMedium)
            Text(
                match.name,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(Icons.Rounded.Add, contentDescription = "Add ${match.symbol}")
    }
}

/** Shown while a newly added stock's data loads. */
@Composable
private fun LoadingStock(symbol: String, onBack: () -> Unit) {
    Scaffold(
        contentWindowInsets = ScreenInsets,
        topBar = {
            TopAppBar(
                title = { Text(symbol) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") } },
                windowInsets = ScreenInsets,
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            LoadingIndicator()
            Spacer(Modifier.height(12.dp))
            Text("Loading $symbol…", color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                buildAnnotatedString {
                    append(quote.stock.name)
                    if (lockedUntil != null) {
                        withStyle(SpanStyle(color = lockedUntil.color(AppTheme.isDark), fontWeight = FontWeight.Bold)) {
                            append(" · ${lockedUntil.label}")
                        }
                    }
                },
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
