package com.papertrading.ui.leaderboard

import androidx.compose.material3.Icon
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.Icons
import com.papertrading.ui.components.AiBadge
import androidx.compose.animation.AnimatedContent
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.papertrading.AppGraph
import com.papertrading.PlatformBackHandler
import com.papertrading.data.LeaderboardEntry
import com.papertrading.domain.RiskProfile
import com.papertrading.ui.components.ConnectedToggleGroup
import com.papertrading.ui.components.MiniRiskReward
import com.papertrading.ui.components.MorphingBlob
import com.papertrading.ui.components.ScreenInsets
import com.papertrading.ui.components.TierChip
import com.papertrading.ui.components.TraderAvatar
import com.papertrading.ui.theme.AppTheme
import com.papertrading.ui.theme.color
import com.papertrading.ui.theme.containerColor
import com.papertrading.util.formatPercent

enum class LeaderboardSort(val label: String) {
    SCORE("Score"),
    RETURN("Return"),
    LOW_RISK("Low risk"),
}

@Composable
fun LeaderboardScreen(
    graph: AppGraph,
    selectedTraderId: String?,
    onSelect: (String?) -> Unit,
) {
    val entries by graph.leaderboard.entries.collectAsState()

    val motion = MaterialTheme.motionScheme
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val twoPane = maxWidth >= 760.dp
        if (twoPane) {
            val listWidth = (maxWidth * 0.45f).coerceIn(360.dp, 520.dp)
            val selected = entries.firstOrNull { it.profile.id == selectedTraderId } ?: entries.firstOrNull()
            Row(Modifier.fillMaxSize()) {
                LeaderboardList(entries, selected?.profile?.id, onSelect, Modifier.width(listWidth).fillMaxHeight())
                Box(Modifier.weight(1f).fillMaxHeight().padding(top = 8.dp, end = 8.dp, bottom = 8.dp)) {
                    AnimatedContent(
                        targetState = selected?.profile?.id,
                        transitionSpec = { fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) },
                        label = "trader",
                    ) { id ->
                        entries.firstOrNull { it.profile.id == id }?.let {
                            TraderDetail(it, totalTraders = entries.size, onBack = null, modifier = Modifier.clip(MaterialTheme.shapes.extraLarge))
                        }
                    }
                }
            }
        } else {
            PlatformBackHandler(enabled = selectedTraderId != null) { onSelect(null) }
            AnimatedContent(
                targetState = selectedTraderId,
                transitionSpec = {
                    val forward = targetState != null
                    val spec = motion.defaultSpatialSpec<IntOffset>()
                    (slideInHorizontally(spec) { if (forward) it / 3 else -it / 3 } + fadeIn()) togetherWith
                        (slideOutHorizontally(spec) { if (forward) -it / 3 else it / 3 } + fadeOut())
                },
                label = "leaderboard",
            ) { id ->
                val entry = id?.let { traderId -> entries.firstOrNull { it.profile.id == traderId } }
                if (entry == null) {
                    LeaderboardList(entries, null, onSelect, Modifier.fillMaxSize())
                } else {
                    TraderDetail(entry, totalTraders = entries.size, onBack = { onSelect(null) })
                }
            }
        }
    }
}

@Composable
private fun LeaderboardList(
    entries: List<LeaderboardEntry>,
    selectedId: String?,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var filter by rememberSaveable { mutableStateOf<RiskProfile?>(null) }
    var sort by rememberSaveable { mutableStateOf(LeaderboardSort.SCORE) }
    var humansOnly by rememberSaveable { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    val visible = entries
        .filter { filter == null || it.score.riskProfile == filter }
        .filter { !humansOnly || !it.profile.isAi }
        .let { list ->
            when (sort) {
                LeaderboardSort.SCORE -> list.sortedBy { it.rank }
                LeaderboardSort.RETURN -> list.sortedByDescending { it.totalReturn }
                LeaderboardSort.LOW_RISK -> list.sortedWith(compareBy<LeaderboardEntry> { it.score.risk }.thenBy { it.rank })
            }
        }
    val showPodium = filter == null && !humansOnly && sort == LeaderboardSort.SCORE && visible.size >= 3
    val me = entries.firstOrNull { it.isCurrentUser }

    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = ScreenInsets,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("League") },
                subtitle = {
                    Text(if (me != null) "You're #${me.rank} of ${entries.size} · ranked by risk-adjusted score" else "Ranked by risk-adjusted score")
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        if (entries.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { LoadingIndicator() }
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item(key = "controls") {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ConnectedToggleGroup(
                        options = LeaderboardSort.entries,
                        selected = sort,
                        onSelect = { sort = it },
                        label = { it.label },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            item(key = "filters") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        FilterChip(
                            selected = humansOnly,
                            onClick = { humansOnly = !humansOnly },
                            label = { Text("Humans only") },
                            leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        )
                    }
                    item { FilterChip(selected = filter == null, onClick = { filter = null }, label = { Text("All profiles") }) }
                    items(RiskProfile.entries) { profile ->
                        FilterChip(
                            selected = filter == profile,
                            onClick = { filter = if (filter == profile) null else profile },
                            label = { Text(profile.label) },
                        )
                    }
                }
            }
            if (showPodium) {
                item(key = "podium") {
                    Podium(visible.take(3), onSelect, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                }
            }
            val rows = if (showPodium) visible.drop(3) else visible
            if (rows.isEmpty() && !showPodium) {
                item(key = "empty") {
                    Text(
                        if (humansOnly) "No human traders here yet. AI profiles fill the league until real users arrive." else "No traders in this risk profile yet.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp),
                    )
                }
            }
            items(rows, key = { it.profile.id }) { entry ->
                LeaderRow(
                    entry = entry,
                    sort = sort,
                    selected = entry.profile.id == selectedId,
                    onClick = { onSelect(entry.profile.id) },
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }
}

@Composable
private fun Podium(top: List<LeaderboardEntry>, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    // Visual order: 2nd, 1st, 3rd.
    val order = listOf(1, 0, 2)
    val heights = listOf(112.dp, 80.dp, 60.dp)
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        order.forEach { index ->
            val entry = top[index]
            val dark = AppTheme.isDark
            val tierColor = entry.score.tier.color(dark)
            Column(
                Modifier.weight(1f).clip(MaterialTheme.shapes.large).clickable { onSelect(entry.profile.id) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val avatarSize = if (index == 0) 76.dp else 60.dp
                Box(contentAlignment = Alignment.Center) {
                    if (index == 0) {
                        MorphingBlob(
                            start = MaterialShapes.Sunny,
                            end = MaterialShapes.SoftBurst,
                            color = entry.score.tier.containerColor(dark),
                            modifier = Modifier.size(avatarSize + 28.dp),
                        )
                    }
                    TraderAvatar(entry.profile.avatar, size = avatarSize)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    entry.profile.displayName.substringBefore(' '),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (entry.profile.isAi) AiBadge()
                Text(
                    entry.score.rating.toString(),
                    style = MaterialTheme.typography.titleLarge,
                    color = tierColor,
                    fontWeight = FontWeight.Black,
                )
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(heights[index])
                        .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 8.dp, bottomEnd = 8.dp))
                        .background(
                            when (index) {
                                0 -> MaterialTheme.colorScheme.primaryContainer
                                1 -> MaterialTheme.colorScheme.secondaryContainer
                                else -> MaterialTheme.colorScheme.tertiaryContainer
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "${index + 1}",
                        style = MaterialTheme.typography.displaySmall,
                        textAlign = TextAlign.Center,
                        color = when (index) {
                            0 -> MaterialTheme.colorScheme.onPrimaryContainer
                            1 -> MaterialTheme.colorScheme.onSecondaryContainer
                            else -> MaterialTheme.colorScheme.onTertiaryContainer
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun LeaderRow(
    entry: LeaderboardEntry,
    sort: LeaderboardSort,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val market = AppTheme.marketColors
    val background = when {
        entry.isCurrentUser -> MaterialTheme.colorScheme.primaryContainer
        selected -> MaterialTheme.colorScheme.secondaryContainer
        else -> Color.Transparent
    }
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .clip(MaterialTheme.shapes.large)
            .background(background)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "${entry.rank}",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(32.dp),
        )
        Spacer(Modifier.width(8.dp))
        TraderAvatar(entry.profile.avatar, size = 44.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (entry.isCurrentUser) "${entry.profile.displayName} (you)" else entry.profile.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (entry.profile.isAi) {
                    Spacer(Modifier.width(6.dp))
                    AiBadge()
                }
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TierChip(entry.score.tier, provisional = entry.score.isProvisional)
                Spacer(Modifier.width(6.dp))
                Text(
                    entry.score.riskProfile.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        MiniRiskReward(entry.score)
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.width(64.dp)) {
            when (sort) {
                LeaderboardSort.RETURN -> {
                    Text(
                        entry.totalReturn.formatPercent(1),
                        style = MaterialTheme.typography.titleMedium,
                        color = market.forChange(entry.totalReturn),
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                    )
                    Text("return", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                LeaderboardSort.LOW_RISK -> {
                    Text(entry.score.risk.toString(), style = MaterialTheme.typography.titleMedium, color = market.risk, fontWeight = FontWeight.Black)
                    Text("risk", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                LeaderboardSort.SCORE -> {
                    Text(entry.score.rating.toString(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black)
                    Text("rating", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
