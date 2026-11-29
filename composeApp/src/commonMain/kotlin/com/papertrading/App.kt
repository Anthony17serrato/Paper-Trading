package com.papertrading

import com.papertrading.ui.components.OfflineBanner
import com.papertrading.ui.components.NoConnectionScreen
import com.papertrading.ui.components.LocalOnline
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Home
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
import com.papertrading.ui.leaderboard.LeagueScreen
import com.papertrading.ui.game.GameEventDialog
import com.papertrading.ui.debug.DebugActions
import com.papertrading.ui.debug.LocalDebugActions
import com.papertrading.ui.debug.PlatformDebug
import com.papertrading.domain.LeagueResult
import androidx.compose.runtime.CompositionLocalProvider
import com.papertrading.ui.game.WeeklyResultScreen
import androidx.compose.animation.scaleOut
import androidx.compose.animation.AnimatedVisibility
import com.papertrading.ui.home.HomeScreen
import com.papertrading.ui.markets.MarketsScreen
import com.papertrading.ui.markets.TicketRequest
import com.papertrading.ui.markets.toTicketRequest
import com.papertrading.ui.onboarding.OnboardingScreen
import com.papertrading.ui.profile.ProfileScreen
import com.papertrading.ui.theme.PaperTradingTheme
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

@Composable
fun App(
    graph: AppGraph,
    debug: PlatformDebug? = null,
    notifications: PlatformNotifications? = null,
    analytics: Analytics = NoAnalytics,
) {
    val settings by graph.trading.settings.collectAsState()
    val session by graph.trading.session.collectAsState()
    val online by graph.connectivity.online.collectAsState()
    val quotes by graph.market.quotes.collectAsState()
    val gatedAnalytics = remember(analytics) { GatedAnalytics(analytics) }
    // Network detection runs only while the app is on screen.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, graph) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> graph.setForeground(true)
                Lifecycle.Event.ON_STOP -> graph.setForeground(false)
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            graph.setForeground(false)
        }
    }
    // Analytics follow the saved setting, and stay off until it has loaded.
    val settingsLoaded = session !is SessionState.Loading
    LaunchedEffect(settingsLoaded, settings.analyticsEnabled) { gatedAnalytics.setEnabled(settingsLoaded && settings.analyticsEnabled) }

    PaperTradingTheme(themeMode = settings.themeMode, dynamicColor = settings.dynamicColor) {
        CompositionLocalProvider(
            LocalPlatformNotifications provides notifications,
            LocalOnline provides online,
            LocalAnalytics provides gatedAnalytics,
        ) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                Box(Modifier.fillMaxSize()) {
                    // The app needs a connection: with nothing loaded yet, explain instead of showing empty screens.
                    if (!online && quotes.isEmpty()) {
                        NoConnectionScreen()
                    } else {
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
                                else -> (session as? SessionState.Active)?.account?.let { MainScaffold(graph, it, debug) }
                            }
                        }
                    }
                    // With data loaded, keep it visible (marked by the banner) and pause actions until reconnected.
                    OfflineBanner(visible = !online, modifier = Modifier.align(Alignment.TopCenter))
                }
            }
        }
    }
}

/** Three tabs that mirror the core loop: how am I doing → trade → who's winning. */
enum class Destination(val label: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    HOME("Home", Icons.Outlined.Home, Icons.Rounded.Home),
    TRADE("Trade", Icons.AutoMirrored.Outlined.ShowChart, Icons.AutoMirrored.Rounded.ShowChart),
    LEAGUE("League", Icons.Outlined.EmojiEvents, Icons.Rounded.EmojiEvents),
}

/**
 * Top-level adaptive shell. The expressive [NavigationSuiteScaffold] shows a short navigation bar on
 * compact windows and a wide navigation rail on medium / expanded windows (tablets, foldables,
 * landscape, desktop).
 */
@Composable
private fun MainScaffold(graph: AppGraph, account: Account, debug: PlatformDebug?) {
    val analytics = LocalAnalytics.current
    val seen: (com.papertrading.domain.LeagueResult) -> Unit = { result ->
        analytics.log(AnalyticsEvent.WEEKLY_RESULT_SEEN, mapOf("outcome" to result.outcome.name.lowercase(), "league" to result.league.name.lowercase()))
        graph.trading.markResultSeen(result.week)
    }
    var destination by rememberSaveable { mutableStateOf(Destination.HOME) }
    var showProfile by rememberSaveable { mutableStateOf(false) }
    var selectedSymbol by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedTraderId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingTicket by remember { mutableStateOf<TicketRequest?>(null) }
    var gameEvent by remember { mutableStateOf<GameEvent?>(null) }
    LaunchedEffect(graph) {
        graph.trading.gameEvents.collect { event ->
            // Week results get the full-screen treatment below, driven by persisted state.
            if (event is GameEvent.Busted) analytics.log(AnalyticsEvent.RUN_BUSTED)
            if (event is GameEvent.WeekFinished) graph.trading.acknowledgeGameEvent() else gameEvent = event
        }
    }
    gameEvent?.let { event ->
        GameEventDialog(
            event = event,
            onDismiss = {
                gameEvent = null
                graph.trading.acknowledgeGameEvent()
            },
            onStartNewRun = {
                analytics.log(AnalyticsEvent.NEW_RUN)
                graph.trading.startNewRun()
                showProfile = false
                destination = Destination.HOME
            },
        )
    }
    val openTrader: (String) -> Unit = { id ->
        selectedTraderId = id
        destination = Destination.LEAGUE
    }
    val openStock: (String) -> Unit = { symbol ->
        selectedSymbol = symbol
        destination = Destination.TRADE
    }
    val copyTrade: (FeedItem) -> Unit = { item ->
        pendingTicket = item.toTicketRequest()
        openStock(item.trade.symbol)
    }

    val motion = MaterialTheme.motionScheme
    // An unseen weekly result covers the whole app on the next entry, however the app was opened
    // (launcher, notification or resume). It is state-driven, so it survives process death.
    var previewResult by remember { mutableStateOf<LeagueResult?>(null) }
    val unseenResult = account.unseenResult ?: previewResult
    val debugActions = debug?.let {
        DebugActions(
            previewResult = { previewResult = it },
            replayLastResult = if (account.leagueHistory.isNotEmpty()) graph.trading::replayLastResult else null,
            sendTestNotification = it.sendTestNotification,
        )
    }
    val weeksSettled = account.leagueHistory.count { it.week > account.lastSeenResultWeek }
    CompositionLocalProvider(LocalDebugActions provides debugActions) {
    Box(Modifier.fillMaxSize()) {
    NavigationSuiteScaffold(
        navigationItems = {
            Destination.entries.forEach { item ->
                val selected = item == destination
                NavigationSuiteItem(
                    selected = selected,
                    onClick = {
                        if (selected) {
                            // Re-selecting a tab pops it back to its root.
                            if (item == Destination.TRADE) selectedSymbol = null
                            if (item == Destination.LEAGUE) selectedTraderId = null
                        }
                        showProfile = false
                        if (item != destination) analytics.log(AnalyticsEvent.TAB_VIEWED, mapOf("tab" to item.name.lowercase()))
                        destination = item
                    },
                    icon = { Icon(if (selected) item.selectedIcon else item.icon, contentDescription = null) },
                    label = { Text(item.label) },
                )
            }
        },
    ) {
        // Profile is a secondary screen opened from the avatar on Home, not a tab.
        PlatformBackHandler(enabled = showProfile) { showProfile = false }
        AnimatedContent(
            targetState = if (showProfile) null else destination,
            transitionSpec = { fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) },
            label = "destination",
        ) { current ->
            when (current) {
                null -> ProfileScreen(graph = graph, account = account, onBack = { showProfile = false })
                Destination.HOME -> HomeScreen(
                    graph = graph,
                    account = account,
                    onOpenProfile = { showProfile = true },
                    onOpenStock = openStock,
                    onOpenLeague = { destination = Destination.LEAGUE },
                    onStartTrading = { selectedSymbol = null; destination = Destination.TRADE },
                )
                Destination.TRADE -> MarketsScreen(
                    graph = graph,
                    account = account,
                    selectedSymbol = selectedSymbol,
                    onSelect = { selectedSymbol = it },
                    ticketRequest = pendingTicket,
                    onTicketRequestConsumed = { pendingTicket = null },
                    onOpenTrader = openTrader,
                )
                Destination.LEAGUE -> LeagueScreen(
                    graph = graph,
                    account = account,
                    selectedTraderId = selectedTraderId,
                    onSelect = { selectedTraderId = it },
                    onCopy = copyTrade,
                )
            }
        }
    }
    AnimatedVisibility(
        visible = unseenResult != null,
        enter = fadeIn(motion.slowEffectsSpec()) + scaleIn(motion.slowSpatialSpec(), initialScale = 1.08f),
        exit = fadeOut(motion.defaultEffectsSpec()) + scaleOut(motion.defaultSpatialSpec(), targetScale = 0.94f),
    ) {
        // Keep the last result while the exit animation runs.
        var shown by remember { mutableStateOf(unseenResult) }
        if (unseenResult != null) shown = unseenResult
        shown?.let { result ->
            WeeklyResultScreen(
                result = result,
                weeksSettled = weeksSettled.coerceAtLeast(1),
                onContinue = {
                    if (result == previewResult) previewResult = null else seen(result)
                },
                onViewLeague = {
                    if (result == previewResult) previewResult = null else seen(result)
                    showProfile = false
                    selectedTraderId = null
                    destination = Destination.LEAGUE
                },
            )
        }
    }
    }
    }
}
