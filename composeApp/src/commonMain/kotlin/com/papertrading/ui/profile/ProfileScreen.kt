package com.papertrading.ui.profile

import androidx.compose.material.icons.rounded.NotificationsActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.produceState
import com.papertrading.PlatformNotifications
import com.papertrading.NotificationAccess
import com.papertrading.LocalPlatformNotifications
import androidx.compose.ui.unit.em
import com.papertrading.ui.components.fitting
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Arrangement
import com.papertrading.ui.debug.DebugMenuCard
import com.papertrading.ui.debug.LocalDebugActions
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import com.papertrading.data.MarketStatus
import com.papertrading.data.AppSettings
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import com.papertrading.util.formatPercent
import com.papertrading.util.formatDecimal
import com.papertrading.ui.theme.AppTheme
import com.papertrading.data.StockCatalog
import com.papertrading.domain.Progression
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material.icons.rounded.RestartAlt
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.papertrading.AppGraph
import com.papertrading.data.LeaguePolicy
import com.papertrading.data.ThemeMode
import com.papertrading.domain.Account
import com.papertrading.domain.WeekOutcome
import com.papertrading.domain.LeagueRules
import com.papertrading.domain.ScoreEngine
import com.papertrading.domain.Tier
import com.papertrading.platformSupportsDynamicColor
import com.papertrading.ui.components.AppShapes
import com.papertrading.ui.components.ConnectedToggleGroup
import com.papertrading.ui.components.MorphingBlob
import com.papertrading.ui.components.ScreenInsets
import com.papertrading.ui.components.SectionCard
import com.papertrading.ui.components.TierBadge
import com.papertrading.ui.components.avatarColor
import com.papertrading.ui.leaderboard.ScoreBreakdownCard
import com.papertrading.util.formatMoney

@Composable
fun ProfileScreen(graph: AppGraph, account: Account, onBack: () -> Unit) {
    val debugActions = LocalDebugActions.current
    val entries by graph.leaderboard.entries.collectAsState()
    val settings by graph.trading.settings.collectAsState()
    val me = entries.firstOrNull { it.isCurrentUser }
    val profile = account.profile
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var confirmReset by remember { mutableStateOf(false) }
    val bestTier = (account.pastRuns.map { it.peakTier } + account.peakTier).max()
    var confirmDelete by remember { mutableStateOf(false) }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = ScreenInsets,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("Profile") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                },
                subtitle = { Text("@${profile.handle}") },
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
            item(key = "header") {
                SectionCard(color = MaterialTheme.colorScheme.tertiaryContainer, padding = 24.dp) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        MorphingBlob(
                            start = AppShapes.avatar(profile.avatar.shape),
                            end = AppShapes.tier(account.league),
                            color = avatarColor(profile.avatar.hue),
                            modifier = Modifier.size(128.dp),
                        ) { Text(profile.avatar.emoji, fontSize = 56.sp) }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            profile.displayName,
                            // Line height in em so it tightens with the text when the name auto-sizes down.
                            style = MaterialTheme.typography.headlineMedium.copy(lineHeight = 1.2.em),
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            autoSize = fitting(MaterialTheme.typography.headlineMedium, minScale = 0.6f),
                        )
                        if (profile.bio.isNotBlank()) {
                            Text(
                                profile.bio,
                                style = MaterialTheme.typography.bodyLarge,
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            listOfNotNull(me?.let { "#${it.rank}" }, "Run #${account.runNumber}", "Best: ${bestTier.label}").joinToString(" · "),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                }
            }
            me?.let { entry ->
                item(key = "score") { ScoreBreakdownCard(entry.score) }
            }
            if (account.leagueHistory.isNotEmpty()) {
                item(key = "weeks") { LeagueHistoryCard(account) }
            }
            item(key = "career") {
                CareerCard(account, currentRating = me?.score?.rating, currentEquity = me?.equity, onNewRun = { confirmReset = true })
            }
            item(key = "market-data") {
                val status by graph.market.status.collectAsState()
                MarketDataCard(
                    settings = settings,
                    status = status,
                    onSave = { keyId, secret -> graph.trading.updateSettings { it.copy(alpacaKeyId = keyId.trim(), alpacaSecret = secret.trim()) } },
                    onDisconnect = { graph.trading.updateSettings { it.copy(alpacaKeyId = "", alpacaSecret = "") } },
                )
            }
            item(key = "how") { HowScoringWorksCard() }
            debugActions?.let { actions ->
                item(key = "debug") { DebugMenuCard(actions, account) }
            }
            item(key = "settings") {
                SectionCard {
                    Text("Settings", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(12.dp))
                    Text("Theme", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(6.dp))
                    ConnectedToggleGroup(
                        options = ThemeMode.entries,
                        selected = settings.themeMode,
                        onSelect = { mode -> graph.trading.updateSettings { it.copy(themeMode = mode) } },
                        label = { it.name.lowercase().replaceFirstChar(Char::uppercase) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (platformSupportsDynamicColor) {
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Wallpaper colours", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Use Material You dynamic colour",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = settings.dynamicColor,
                                onCheckedChange = { enabled -> graph.trading.updateSettings { it.copy(dynamicColor = enabled) } },
                            )
                        }
                    }
                    LocalPlatformNotifications.current?.let { notifications ->
                        Spacer(Modifier.height(12.dp))
                        NotificationsSetting(notifications)
                    }
                    Spacer(Modifier.height(12.dp))
                    TextButton(
                        onClick = { confirmDelete = true },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Delete profile")
                    }
                }
            }
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            icon = { Icon(Icons.Rounded.RestartAlt, contentDescription = null) },
            title = { Text("Start run #${account.runNumber + 1}?") },
            text = {
                Text(
                    "Run #${account.runNumber} is archived to your career. You restart with " +
                        "${Progression.STARTING_BALANCE.formatMoney(0)} at Bronze; your rating restarts from placement " +
                        "and trading power must be earned again.",
                )
            },
            confirmButton = {
                TextButton(onClick = { graph.trading.startNewRun(); confirmReset = false }) { Text("Start new run") }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            icon = { Icon(Icons.Rounded.DeleteForever, contentDescription = null) },
            title = { Text("Delete profile?") },
            text = { Text("This permanently removes your profile, portfolio and league history from this device.") },
            confirmButton = {
                TextButton(
                    onClick = { graph.trading.deleteProfile(); confirmDelete = false },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun HowScoringWorksCard() {
    var expanded by remember { mutableStateOf(false) }
    SectionCard(onClick = { expanded = !expanded }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("How it works", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null)
        }
        if (!expanded) {
            Text(
                "Scoring, tiers, unlocks and AI traders",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@SectionCard
        }
        Spacer(Modifier.height(8.dp))
        val points = listOf(
            "Reward (0–100)" to "Total return (40%), win rate (25%) and profit factor (35%).",
            "Risk (0–100)" to "Max drawdown (45%), average position size vs. portfolio (30%) and the spread of your trade returns (25%).",
            "Consistency (0–100)" to "System Quality Number – how reliable your edge is across trades.",
            "Weekly leagues" to "You're placed in a group of ${LeagueRules.GROUP_SIZE} in your league. Every Friday after the close, the top ${LeagueRules.PROMOTED_PER_GROUP} move up a league and the bottom ${LeagueRules.DEMOTED_PER_GROUP} move down. New runs start in Bronze.",
            "Weekly score (0–1000)" to "This week's trades scored for reward, risk and consistency. Counts once you close ${LeagueRules.MIN_WEEKLY_TRADES} trades in the week, so all-in luck doesn't win weeks.",
            "Career rating (0–1000)" to "The same formula over your whole run: the all-time board. 45% risk-discounted reward + 35% consistency + 20% low risk. It phases in over your first ${ScoreEngine.PLACEMENT_TRADES} closed trades, from ${ScoreEngine.BASELINE_RATING}.",
            "AI traders" to "Profiles marked AI pre-seed the league so it's alive from day one. Once ${LeaguePolicy.MIN_PLACED_HUMANS} real users finish placement, any AI ranked above a real user is retired for good.",
        )
        points.forEach { (title, body) ->
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(16.dp))
        Text("Leagues unlock trading power", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Text(
            "Moving down a league takes the extra power away again.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Tier.entries.forEach { tier ->
            val power = Progression.powerFor(tier)
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TierBadge(tier, size = 32.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(tier.leagueName, style = MaterialTheme.typography.titleSmall)
                    Text(
                        "${power.leverage.formatDecimal(2).trimEnd('0').trimEnd('.')}× buying power · " +
                            "${power.maxPositionFraction.formatPercent(0, showSign = false)} max position",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** The current run plus every archived run, with the restart action. */
@Composable
private fun CareerCard(account: Account, currentRating: Int?, currentEquity: Double?, onNewRun: () -> Unit) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Career", style = MaterialTheme.typography.titleLarge)
                Text(
                    "${account.pastRuns.size + 1} run${if (account.pastRuns.isEmpty()) "" else "s"} · everyone starts at ${Progression.STARTING_BALANCE.formatMoney(0)}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FilledTonalButton(onClick = onNewRun, shapes = ButtonDefaults.shapes()) {
                Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("New run")
            }
        }
        Spacer(Modifier.height(8.dp))
        val equity = currentEquity ?: account.cash
        RunRow(
            title = "Run #${account.runNumber}" + if (account.busted) " · busted" else " · live",
            tier = account.peakTier,
            totalReturn = equity / account.startingBalance - 1,
            rating = currentRating,
            trades = account.trades.size,
            highlight = true,
        )
        account.pastRuns.asReversed().forEach { run ->
            RunRow(
                title = "Run #${run.runNumber}" + if (run.busted) " · busted" else "",
                tier = run.peakTier,
                totalReturn = run.totalReturn,
                rating = run.finalRating,
                trades = run.trades,
                highlight = false,
            )
        }
        if (account.pastRuns.isEmpty()) {
            Text(
                "Not happy with where this run is heading? Start fresh anytime; this run will be kept here.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun RunRow(title: String, tier: Tier, totalReturn: Double, rating: Int?, trades: Int, highlight: Boolean) {
    val market = AppTheme.marketColors
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(if (highlight) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TierBadge(tier, size = 36.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                "Peak ${tier.label} · ${rating ?: "—"} rating · $trades trades",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            totalReturn.formatPercent(1),
            style = MaterialTheme.typography.titleMedium,
            color = market.forChange(totalReturn),
            fontWeight = FontWeight.Black,
        )
    }
}

/** Connect real market data (Alpaca). Keys never leave the device except to call Alpaca. */
@Composable
private fun MarketDataCard(
    settings: AppSettings,
    status: MarketStatus,
    onSave: (String, String) -> Unit,
    onDisconnect: () -> Unit,
) {
    var keyId by remember(settings.alpacaKeyId) { mutableStateOf(settings.alpacaKeyId) }
    var secret by remember(settings.alpacaSecret) { mutableStateOf(settings.alpacaSecret) }
    val market = AppTheme.marketColors
    val (statusText, statusColor) = when (status) {
        MarketStatus.Simulated -> "Simulated prices" to MaterialTheme.colorScheme.onSurfaceVariant
        MarketStatus.Delayed -> "Free prices, delayed ~15 min" to MaterialTheme.colorScheme.onSurfaceVariant
        MarketStatus.Connecting -> "Connecting…" to MaterialTheme.colorScheme.onSurfaceVariant
        is MarketStatus.Live -> (if (status.marketOpen) "Live · market open" else "Live · market closed") to market.gain
        is MarketStatus.Error -> status.message to MaterialTheme.colorScheme.error
    }
    SectionCard {
        Text("Real-time market data", style = MaterialTheme.typography.titleLarge)
        Text(statusText, style = MaterialTheme.typography.labelLarge, color = statusColor)
        Spacer(Modifier.height(8.dp))
        Text(
            "Prices are free and delayed about 15 minutes. For real-time prices, add a free Alpaca key " +
                "(alpaca.markets → paper trading → API keys). Keys are stored only on this device.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = keyId,
            onValueChange = { keyId = it },
            label = { Text("API key ID") },
            singleLine = true,
            shape = MaterialTheme.shapes.large,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = secret,
            onValueChange = { secret = it },
            label = { Text("Secret key") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            shape = MaterialTheme.shapes.large,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { onSave(keyId, secret) },
                enabled = keyId.isNotBlank() && secret.isNotBlank() &&
                    (keyId.trim() != settings.alpacaKeyId || secret.trim() != settings.alpacaSecret),
                shapes = ButtonDefaults.shapes(),
            ) { Text("Connect") }
            if (settings.hasMarketDataKeys) {
                TextButton(onClick = onDisconnect) { Text("Use free delayed prices") }
            }
        }
    }
}

/** The last few finished league weeks. */
@Composable
private fun LeagueHistoryCard(account: Account) {
    val market = AppTheme.marketColors
    SectionCard {
        Text("Recent weeks", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        account.leagueHistory.takeLast(6).asReversed().forEach { result ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                TierBadge(result.league, size = 32.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(result.league.leagueName, style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (result.weeklyScore > 0) "#${result.rank} of ${result.groupSize} · ${result.weeklyScore} pts" else "Not scored",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val (label, color) = when (result.outcome) {
                    WeekOutcome.PROMOTED -> "↑ ${result.newLeague.label}" to market.gain
                    WeekOutcome.DEMOTED -> "↓ ${result.newLeague.label}" to market.loss
                    WeekOutcome.STAYED -> "Stayed" to MaterialTheme.colorScheme.onSurfaceVariant
                }
                Text(label, style = MaterialTheme.typography.labelLarge, color = color, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** The Friday result notification: its purpose, its state, and the one action that changes it. */
@Composable
private fun NotificationsSetting(notifications: PlatformNotifications) {
    val scope = rememberCoroutineScope()
    // Re-checked while visible, so it reflects changes made in the system settings.
    val access by produceState<NotificationAccess?>(null, notifications) {
        while (true) {
            value = notifications.access()
            delay(2_000)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Weekly result notification", style = MaterialTheme.typography.titleSmall)
            Text(
                when (access) {
                    NotificationAccess.GRANTED -> "On. One notification every Friday after the close."
                    NotificationAccess.DENIED -> "Off. Turn it on in your phone's settings."
                    else -> "Get your league result every Friday after the close."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        when (access) {
            NotificationAccess.NOT_ASKED -> FilledTonalButton(onClick = { scope.launch { notifications.request() } }) { Text("Turn on") }
            NotificationAccess.DENIED -> FilledTonalButton(onClick = notifications::openSettings) { Text("Settings") }
            NotificationAccess.GRANTED -> Icon(Icons.Rounded.NotificationsActive, contentDescription = "On", tint = MaterialTheme.colorScheme.primary)
            null -> Unit
        }
    }
}
