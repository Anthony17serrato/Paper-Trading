package com.papertrading.ui.markets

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
import androidx.compose.material3.Surface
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
import com.papertrading.ui.live.canCopy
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

private enum class ChartRange(val label: String, val points: Int) {
    ONE_MINUTE("1m", 60),
    FIVE_MINUTES("5m", 300),
    TEN_MINUTES("10m", 600),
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
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var range by rememberSaveable { mutableStateOf(ChartRange.FIVE_MINUTES) }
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
    val symbolFeed = feed.filter { it.trade.symbol == quote.symbol }.take(5)
    var lastPrice by remember { mutableStateOf(quote.price) }
    var rising by remember { mutableStateOf(true) }
    LaunchedEffect(quote.price) {
        rising = quote.price >= lastPrice
        lastPrice = quote.price
    }

    val series = quote.history.takeLast(range.points)
    val shownPrice = scrubIndex?.let { series.getOrNull(it) } ?: quote.price
    val rangeChange = if (series.isEmpty()) 0.0 else shownPrice / series.first() - 1
    val position = account.position(quote.symbol)
    val unlocked = Progression.isUnlocked(quote.stock, Progression.power(account))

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
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .then(if (onBack == null) Modifier else Modifier.navigationBarsPadding())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    FilledTonalButton(
                        onClick = { ticket = TicketRequest(TradeSide.SELL) },
                        enabled = position != null,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.weight(1f).height(56.dp),
                    ) { Text("Sell", style = MaterialTheme.typography.titleMedium) }
                    Button(
                        onClick = { ticket = TicketRequest(TradeSide.BUY) },
                        enabled = unlocked && !account.busted,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.weight(1f).height(56.dp),
                    ) {
                        if (!unlocked) {
                            Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            when {
                                account.busted -> "Run over"
                                !unlocked -> "Unlocks at ${Progression.unlockTier(quote.stock).label}"
                                else -> "Buy"
                            },
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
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
                            if (scrubIndex != null) "${series.size - 1 - scrubIndex!!}s ago" else "past ${range.label}",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item(key = "chart") {
                LineChart(
                    values = series,
                    color = market.forChange(quote.price - (series.firstOrNull() ?: quote.price)),
                    baseline = series.firstOrNull(),
                    onScrub = { scrubIndex = it },
                    modifier = Modifier.fillMaxWidth().height(240.dp),
                )
            }
            item(key = "range") {
                ConnectedToggleGroup(
                    options = ChartRange.entries,
                    selected = range,
                    onSelect = { range = it },
                    label = { it.label },
                    modifier = Modifier.fillMaxWidth(),
                    showCheck = false,
                )
            }
            if (position != null) {
                item(key = "position") {
                    val value = position.quantity * quote.price
                    val pnl = value - position.costBasis
                    SectionCard(color = MaterialTheme.colorScheme.secondaryContainer) {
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
                SectionCard(padding = 12.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 8.dp, top = 4.dp)) {
                        LiveDot()
                        Spacer(Modifier.width(8.dp))
                        Text("League trades in ${quote.symbol}", style = MaterialTheme.typography.titleMedium)
                    }
                    Spacer(Modifier.height(4.dp))
                    if (symbolFeed.isEmpty()) {
                        Text(
                            "No one has traded ${quote.symbol} this session yet.",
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
                            onCopy = if (canCopy(item, account)) ({ ticket = item.toTicketRequest() }) else null,
                        )
                    }
                }
            }
            item(key = "stats") {
                SectionCard {
                    Text("Stats", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile("Session open", quote.open.formatMoney(), Modifier.weight(1f))
                        StatTile("Session change", quote.changePercent.formatPercent(), Modifier.weight(1f), valueColor = market.forChange(quote.change))
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile("${range.label} high", (series.maxOrNull() ?: quote.price).formatMoney(), Modifier.weight(1f))
                        StatTile("${range.label} low", (series.minOrNull() ?: quote.price).formatMoney(), Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile("Volatility (σ)", (quote.stock.volatility * 100).formatDecimal(0) + "%", Modifier.weight(1f))
                        StatTile("Sector", quote.stock.sector.label, Modifier.weight(1f))
                    }
                }
            }
            item(key = "about") {
                Text(
                    "${quote.stock.name} is a fictional company. Prices are simulated with a random walk, " +
                        "so higher volatility means bigger swings – and a higher risk score if you size up.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Normal,
                )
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
            onSubmit = { s, qty -> graph.trading.placeOrder(quote.symbol, s, qty) },
            onFilled = { message ->
                ticket = null
                scope.launch { snackbar.showSnackbar(message) }
            },
        )
    }
}
