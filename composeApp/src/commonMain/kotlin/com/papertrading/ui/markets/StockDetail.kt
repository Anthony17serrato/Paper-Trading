package com.papertrading.ui.markets

import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Surface
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.foundation.layout.Box
import com.papertrading.domain.TradeResult
import com.papertrading.LocalAnalytics
import com.papertrading.AnalyticsEvent
import com.papertrading.ui.components.LocalOnline
import com.papertrading.ui.components.FadingActions
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.papertrading.AppGraph
import com.papertrading.domain.Account
import com.papertrading.domain.Quote
import com.papertrading.domain.TradeSide
import com.papertrading.domain.Progression
import com.papertrading.ui.components.LiveDot
import com.papertrading.ui.live.FeedRow
import com.papertrading.ui.live.copyState
import com.papertrading.ui.live.rememberNow
import com.papertrading.ui.components.ChangePill
import com.papertrading.ui.components.ConnectedToggleGroup
import com.papertrading.ui.components.LineChart
import com.papertrading.ui.components.RollingText
import com.papertrading.ui.components.ScreenInsets
import com.papertrading.ui.components.SectionCard
import com.papertrading.ui.components.StatTile
import com.papertrading.ui.components.TickerBadge
import com.papertrading.ui.theme.AppTheme
import com.papertrading.util.formatDecimal
import com.papertrading.util.formatMoney
import com.papertrading.util.formatPercent
import kotlinx.coroutines.launch

private enum class ChartRange(val label: String) {
    DAY("1D"),
    MONTH("1M"),
}

@Composable
fun StockDetail(
    graph: AppGraph,
    quote: Quote,
    account: Account,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    ticketRequest: TicketRequest? = null,
    onTicketRequestConsumed: () -> Unit = {},
    onOpenTrader: (String) -> Unit = {},
) {
    val market = AppTheme.marketColors
    val online = LocalOnline.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    // Prices are 15-minute delayed: today's 15-minute closes, or a month of daily closes.
    val ranges = ChartRange.entries
    var range by rememberSaveable { mutableStateOf(ChartRange.MONTH) }
    val analytics = LocalAnalytics.current
    LaunchedEffect(quote.symbol) {
        graph.market.focus(quote.symbol)
        analytics.log(AnalyticsEvent.STOCK_VIEWED)
    }
    var scrubIndex by remember { mutableStateOf<Int?>(null) }
    var ticket by remember { mutableStateOf<TicketRequest?>(null) }
    LaunchedEffect(ticketRequest) {
        if (ticketRequest != null) {
            ticket = ticketRequest
            onTicketRequestConsumed()
        }
    }
    val feed by graph.leaderboard.feed.collectAsState()
    val now by rememberNow()
    val symbolFeed = feed.filter { it.trade.symbol == quote.symbol }.take(3)
    var lastPrice by remember { mutableStateOf(quote.price) }
    var rising by remember { mutableStateOf(true) }
    LaunchedEffect(quote.price) {
        rising = quote.price >= lastPrice
        lastPrice = quote.price
    }

    val series = when (range) {
        ChartRange.DAY -> quote.history
        ChartRange.MONTH -> (quote.dailyCloses.dropLast(1) + quote.price).takeLast(22)
    }
    val shownPrice = scrubIndex?.let { series.getOrNull(it) } ?: quote.price
    // "Today" for live data is measured against the previous close, like a brokerage app.
    val reference = if (range == ChartRange.DAY) quote.open else series.firstOrNull() ?: quote.price
    val rangeChange = if (reference == 0.0) 0.0 else shownPrice / reference - 1
    val position = account.position(quote.symbol)

    Scaffold(
        modifier = modifier,
        contentWindowInsets = if (onBack == null) WindowInsets(0) else ScreenInsets,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TickerBadge(quote.symbol, quote.stock.sector, size = 36.dp)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(quote.symbol, style = MaterialTheme.typography.titleLarge)
                            Text(
                                quote.stock.name,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                windowInsets = if (onBack == null) WindowInsets(0) else ScreenInsets,
            )
        },
        // Buy / Sell pinned over a fade, so the league trades below visibly continue underneath.
        bottomBar = {
            FadingActions {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .then(if (onBack == null) Modifier else Modifier.navigationBarsPadding())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    FilledTonalButton(
                        onClick = { ticket = TicketRequest(TradeSide.SELL) },
                        enabled = position != null && online,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                    ) { Text("Sell", style = MaterialTheme.typography.titleMedium) }
                    Button(
                        onClick = { ticket = TicketRequest(TradeSide.BUY) },
                        enabled = !account.busted && online,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                    ) {
                        Text(
                            if (account.busted) "Run over" else "Buy",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
            }
        },
    ) { padding ->
        // Content runs under the bottom bar's fade; bottom padding lets its end scroll clear of it.
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = padding.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "price") {
                Column {
                    RollingText(
                        text = shownPrice.formatMoney(),
                        style = MaterialTheme.typography.displayMedium,
                        increasing = rising,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ChangePill(rangeChange, large = true)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            when {
                                range == ChartRange.DAY -> "today"
                                else -> "past month"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item(key = "chart") {
                // The chart and its range sit together in one expressive container.
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(top = 20.dp, bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().height(220.dp), contentAlignment = Alignment.Center) {
                            when {
                                series.size >= 2 -> LineChart(
                                    values = series,
                                    color = market.forChange(quote.price - reference),
                                    baseline = reference,
                                    onScrub = { scrubIndex = it },
                                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                                )
                                quote.chartPending -> ContainedLoadingIndicator(Modifier.size(56.dp))
                                else -> Text(
                                    "No chart for this period yet",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 24.dp),
                                )
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        ConnectedToggleGroup(
                            options = ranges,
                            selected = range,
                            onSelect = {
                                range = it
                                scrubIndex = null
                            },
                            label = { it.label },
                            modifier = Modifier.padding(horizontal = 16.dp).widthIn(max = 240.dp),
                            showCheck = false,
                        )
                    }
                }
            }
            if (position != null) {
                item(key = "position") {
                    val value = position.quantity * quote.price
                    val pnl = value - position.costBasis
                    SectionCard(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.secondaryContainer) {
                        Text("Your position", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            StatTile("Shares", position.quantity.toString(), Modifier.weight(1f))
                            StatTile("Avg cost", position.averageCost.formatMoney(), Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            StatTile("Market value", value.formatMoney(), Modifier.weight(1f))
                            StatTile(
                                "Unrealized P&L",
                                "${pnl.formatMoney(showSign = true)} (${(pnl / position.costBasis).formatPercent()})",
                                Modifier.weight(1f),
                                valueColor = market.forChange(pnl),
                            )
                        }
                    }
                }
            }
            item(key = "live") {
                SectionCard(Modifier.fillMaxWidth(), padding = 12.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 8.dp, top = 4.dp)) {
                        LiveDot()
                        Spacer(Modifier.width(8.dp))
                        Text("League trades in ${quote.symbol}", style = MaterialTheme.typography.titleMedium)
                    }
                    Spacer(Modifier.height(4.dp))
                    if (symbolFeed.isEmpty()) {
                        Text(
                            "No one in your league has traded ${quote.symbol} in the past week.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(8.dp),
                        )
                    }
                    symbolFeed.forEach { item ->
                        FeedRow(
                            item = item,
                            now = now,
                            onClick = { onOpenTrader(item.profile.id) },
                            copy = copyState(item, account, LocalOnline.current),
                            onCopy = { ticket = item.toTicketRequest() },
                        )
                    }
                }
            }
        }
    }

    ticket?.let { request ->
        val prices = graph.market.quotes.value.mapValues { it.value.price }
        val portfolioValue = account.equity(prices)
        val owned = position?.quantity ?: 0
        val maxBuy = Progression.maxBuyQuantity(account, quote.symbol, quote.price, prices)
        val initialQuantity = when {
            request.side == TradeSide.SELL && request.portfolioFraction != null -> owned
            request.portfolioFraction != null -> (request.portfolioFraction * portfolioValue / quote.price).toInt()
                .coerceIn(1, maxOf(1, maxBuy))
            else -> 1
        }
        TradeSheet(
            quote = quote,
            account = account,
            portfolioValue = portfolioValue,
            buyingPower = Progression.buyingPower(account, prices),
            maxBuyQuantity = maxBuy,
            initialSide = request.side,
            initialQuantity = initialQuantity,
            source = request.source,
            onDismiss = { ticket = null },
            onSubmit = { s, qty ->
                graph.trading.placeOrder(quote.symbol, s, qty).also { result ->
                    if (result is TradeResult.Filled) {
                        analytics.log(
                            AnalyticsEvent.TRADE_PLACED,
                            mapOf("side" to s.name.lowercase(), "league" to account.league.name.lowercase(), "copied" to (request.source != null).toString()),
                        )
                    }
                }
            },
            onFilled = { message ->
                ticket = null
                scope.launch { snackbar.showSnackbar(message) }
            },
        )
    }
}
