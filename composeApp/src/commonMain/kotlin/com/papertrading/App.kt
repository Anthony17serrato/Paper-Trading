package com.papertrading

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.papertrading.data.FeedItem
import com.papertrading.data.GameEvent
import com.papertrading.data.SessionState
import com.papertrading.domain.Account
import com.papertrading.ui.leaderboard.LeaderboardScreen
import com.papertrading.ui.game.GameEventDialog
import com.papertrading.ui.live.LiveScreen
import com.papertrading.ui.markets.MarketsScreen
import com.papertrading.ui.markets.TicketRequest
import com.papertrading.ui.markets.toTicketRequest
import com.papertrading.ui.onboarding.OnboardingScreen
import com.papertrading.ui.portfolio.PortfolioScreen
import com.papertrading.ui.profile.ProfileScreen
import com.papertrading.ui.theme.PaperTradingTheme

@Composable
fun App(graph: AppGraph) {
    val settings by graph.trading.settings.collectAsState()
    val session by graph.trading.session.collectAsState()

    PaperTradingTheme(themeMode = settings.themeMode, dynamicColor = settings.dynamicColor) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            AnimatedContent(
                targetState = session::class,
                transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.96f)) togetherWith fadeOut() },
                label = "session",
            ) { kind ->
                when (kind) {
                    SessionState.Loading::class -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        LoadingIndicator()
                    }
                    SessionState.Onboarding::class -> OnboardingScreen(
                        takenHandles = graph.leaderboard.entries.value.map { it.profile.handle }.toSet(),
                        onCreate = graph.trading::createProfile,
                    )
                    else -> (session as? SessionState.Active)?.account?.let { MainScaffold(graph, it) }
                }
            }
        }
    }
}

enum class Destination(val label: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    PORTFOLIO("Portfolio", Icons.Outlined.PieChart, Icons.Rounded.PieChart),
    MARKETS("Markets", Icons.AutoMirrored.Outlined.ShowChart, Icons.AutoMirrored.Rounded.ShowChart),
    LIVE("Live", Icons.Outlined.Bolt, Icons.Rounded.Bolt),
    LEADERBOARD("League", Icons.Outlined.EmojiEvents, Icons.Rounded.EmojiEvents),
    PROFILE("Profile", Icons.Outlined.AccountCircle, Icons.Rounded.AccountCircle),
}

/**
 * Top-level adaptive shell. The expressive [NavigationSuiteScaffold] shows a short navigation bar on
 * compact windows and a wide navigation rail on medium / expanded windows (tablets, foldables,
 * landscape, desktop).
 */
@Composable
private fun MainScaffold(graph: AppGraph, account: Account) {
    var destination by rememberSaveable { mutableStateOf(Destination.PORTFOLIO) }
    var selectedSymbol by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedTraderId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingTicket by remember { mutableStateOf<TicketRequest?>(null) }
    var gameEvent by remember { mutableStateOf<GameEvent?>(null) }
    LaunchedEffect(graph) { graph.trading.gameEvents.collect { gameEvent = it } }
    gameEvent?.let { event ->
        GameEventDialog(
            event = event,
            onDismiss = {
                gameEvent = null
                graph.trading.acknowledgeGameEvent()
            },
            onStartNewRun = {
                graph.trading.startNewRun()
                destination = Destination.PORTFOLIO
            },
        )
    }
    val openTrader: (String) -> Unit = { id ->
        selectedTraderId = id
        destination = Destination.LEADERBOARD
    }
    val openStock: (String) -> Unit = { symbol ->
        selectedSymbol = symbol
        destination = Destination.MARKETS
    }
    val copyTrade: (FeedItem) -> Unit = { item ->
        pendingTicket = item.toTicketRequest()
        openStock(item.trade.symbol)
    }

    val motion = MaterialTheme.motionScheme
    NavigationSuiteScaffold(
        navigationItems = {
            Destination.entries.forEach { item ->
                val selected = item == destination
                NavigationSuiteItem(
                    selected = selected,
                    onClick = {
                        if (selected) {
                            // Re-selecting a tab pops it back to its root.
                            if (item == Destination.MARKETS) selectedSymbol = null
                            if (item == Destination.LEADERBOARD) selectedTraderId = null
                        }
                        destination = item
                    },
                    icon = { Icon(if (selected) item.selectedIcon else item.icon, contentDescription = null) },
                    label = { Text(item.label) },
                )
            }
        },
    ) {
        AnimatedContent(
            targetState = destination,
            transitionSpec = { fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) },
            label = "destination",
        ) { current ->
            when (current) {
                Destination.PORTFOLIO -> PortfolioScreen(
                    graph = graph,
                    account = account,
                    onOpenStock = openStock,
                    onOpenLeaderboard = { destination = Destination.LEADERBOARD },
                    onExploreMarkets = { selectedSymbol = null; destination = Destination.MARKETS },
                    onOpenLive = { destination = Destination.LIVE },
                    onOpenTrader = openTrader,
                    onCopy = copyTrade,
                )
                Destination.MARKETS -> MarketsScreen(
                    graph = graph,
                    account = account,
                    selectedSymbol = selectedSymbol,
                    onSelect = { selectedSymbol = it },
                    ticketRequest = pendingTicket,
                    onTicketRequestConsumed = { pendingTicket = null },
                    onOpenTrader = openTrader,
                )
                Destination.LIVE -> LiveScreen(
                    graph = graph,
                    account = account,
                    onOpenTrader = openTrader,
                    onOpenStock = openStock,
                    onCopy = copyTrade,
                )
                Destination.LEADERBOARD -> LeaderboardScreen(
                    graph = graph,
                    selectedTraderId = selectedTraderId,
                    onSelect = { selectedTraderId = it },
                )
                Destination.PROFILE -> ProfileScreen(graph = graph, account = account)
            }
        }
    }
}
