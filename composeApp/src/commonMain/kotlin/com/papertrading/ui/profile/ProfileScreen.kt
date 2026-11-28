package com.papertrading.ui.profile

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.papertrading.data.ThemeMode
import com.papertrading.domain.Account
import com.papertrading.domain.ScoreEngine
import com.papertrading.domain.Tier
import com.papertrading.platformSupportsDynamicColor
import com.papertrading.ui.components.AppShapes
import com.papertrading.ui.components.ConnectedToggleGroup
import com.papertrading.ui.components.MorphingBlob
import com.papertrading.ui.components.ScreenInsets
import com.papertrading.ui.components.SectionCard
import com.papertrading.ui.components.StatTile
import com.papertrading.ui.components.TierBadge
import com.papertrading.ui.components.avatarColor
import com.papertrading.ui.leaderboard.ScoreBreakdownCard
import com.papertrading.util.formatMoney
import com.papertrading.util.formatRelativeTime

@Composable
fun ProfileScreen(graph: AppGraph, account: Account) {
    val entries by graph.leaderboard.entries.collectAsState()
    val settings by graph.trading.settings.collectAsState()
    val me = entries.firstOrNull { it.isCurrentUser }
    val profile = account.profile
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var confirmReset by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = ScreenInsets,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("Profile") },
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
                            end = AppShapes.tier(me?.score?.tier ?: Tier.BRONZE),
                            color = avatarColor(profile.avatar.hue),
                            modifier = Modifier.size(128.dp),
                        ) { Text(profile.avatar.emoji, fontSize = 56.sp) }
                        Spacer(Modifier.height(12.dp))
                        Text(profile.displayName, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onTertiaryContainer)
                        if (profile.bio.isNotBlank()) {
                            Text(
                                profile.bio,
                                style = MaterialTheme.typography.bodyLarge,
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            StatTile("Rank", me?.let { "#${it.rank}" } ?: "—", Modifier.weight(1f))
                            StatTile("Appetite", profile.riskAppetite.label, Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            StatTile("Started with", account.startingBalance.formatMoney(0), Modifier.weight(1f))
                            StatTile("Joined", formatRelativeTime(profile.createdAt), Modifier.weight(1f))
                        }
                    }
                }
            }
            me?.let { entry ->
                item(key = "score") { ScoreBreakdownCard(entry.score) }
            }
            item(key = "how") { HowScoringWorksCard() }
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
                    Spacer(Modifier.height(20.dp))
                    OutlinedButton(
                        onClick = { confirmReset = true },
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Reset portfolio")
                    }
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
            icon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
            title = { Text("Reset portfolio?") },
            text = { Text("Your cash returns to ${account.startingBalance.formatMoney(0)} and all positions and trade history are cleared. Your rating restarts from placement.") },
            confirmButton = {
                TextButton(onClick = { graph.trading.resetPortfolio(); confirmReset = false }) { Text("Reset") }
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
    SectionCard {
        Text("How the score works", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        val points = listOf(
            "Reward (0–100)" to "Total return (40%), win rate (25%) and profit factor (35%).",
            "Risk (0–100)" to "Max drawdown (45%), average position size vs. portfolio (30%) and the spread of your trade returns (25%).",
            "Consistency (0–100)" to "System Quality Number – how reliable your edge is across trades.",
            "Rating (0–1000)" to "45% risk-discounted reward + 35% consistency + 20% low risk. Big wins earned with oversized bets score lower than steady, well-sized gains.",
            "Placement" to "Everyone starts at ${ScoreEngine.BASELINE_RATING}. Your history phases in over your first ${ScoreEngine.PLACEMENT_TRADES} closed trades.",
        )
        points.forEach { (title, body) ->
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(16.dp))
        Text("Tiers", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Tier.entries.forEach { tier ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    TierBadge(tier, size = 40.dp)
                    Spacer(Modifier.height(4.dp))
                    Text(tier.label, style = MaterialTheme.typography.labelSmall)
                    Text("${tier.minRating}+", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
