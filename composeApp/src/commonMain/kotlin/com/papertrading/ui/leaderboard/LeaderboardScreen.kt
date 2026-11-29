package com.papertrading.ui.leaderboard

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
import com.papertrading.data.FeedItem
import com.papertrading.data.LeaderboardEntry
import com.papertrading.data.remote.OnlineStatus
import com.papertrading.domain.Account
import com.papertrading.ui.components.AiBadge
import com.papertrading.ui.components.ConnectedToggleGroup
import com.papertrading.ui.components.LiveDot
import com.papertrading.ui.components.MorphingBlob
import com.papertrading.ui.components.ScreenInsets
import com.papertrading.ui.components.TierChip
import com.papertrading.ui.components.TraderAvatar
import com.papertrading.ui.live.FeedRow
import com.papertrading.ui.live.canCopy
import com.papertrading.ui.live.rememberNow
import com.papertrading.ui.theme.AppTheme
import com.papertrading.ui.theme.color
import com.papertrading.ui.theme.containerColor

/** The two views of the league: who's winning, and what they're doing right now. */
enum class LeagueView(val label: String) { RANKINGS("Rankings"), LIVE("Live trades") }

/**
 * League = rankings + live trades, one toggle apart. Side-by-side with the trader's page on wide
 * windows; push/pop on phones.
 */
@Composable
fun LeagueScreen(
    graph: AppGraph,
    account: Account,
    selectedTraderId: String?,
    onSelect: (String?) -> Unit,
    onCopy: (FeedItem) -> Unit,
) {
    val entries by graph.leaderboard.entries.collectAsState()
    val motion = MaterialTheme.motionScheme

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val twoPane = maxWidth >= 760.dp
        if (twoPane) {
            val listWidth = (maxWidth * 0.45f).coerceIn(360.dp, 520.dp)
            val selected = entries.firstOrNull { it.profile.id == selectedTraderId } ?: entries.firstOrNull()
            Row(Modifier.fillMaxSize()) {
                LeagueList(graph, account, entries, selected?.profile?.id, onSelect, onCopy, Modifier.width(listWidth).fillMaxHeight())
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
                label = "league",
            ) { id ->
                val entry = id?.let { traderId -> entries.firstOrNull { it.profile.id == traderId } }
                if (entry == null) {
                    LeagueList(graph, account, entries, null, onSelect, onCopy, Modifier.fillMaxSize())
                } else {
                    TraderDetail(entry, totalTraders = entries.size, onBack = { onSelect(null) })
                }
            }
        }
    }
}

@Composable
private fun LeagueList(
    graph: AppGraph,
    account: Account,
    entries: List<LeaderboardEntry>,
    selectedId: String?,
    onSelect: (String) -> Unit,
    onCopy: (FeedItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    var view by rememberSaveable { mutableStateOf(LeagueView.RANKINGS) }
    var humansOnly by rememberSaveable { mutableStateOf(false) }
    var topTenOnly by rememberSaveable { mutableStateOf(true) }
    val feed by graph.leaderboard.feed.collectAsState()
    val now by rememberNow()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val me = entries.firstOrNull { it.isCurrentUser }
    val onlineStatus by graph.online.status.collectAsState()

    val ranked = entries.filter { !humansOnly || !it.profile.isAi }
    val showPodium = !humansOnly && ranked.size >= 3
    val trades = feed.filter { !topTenOnly || it.rank <= 10 }

    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = ScreenInsets,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("League") },
                subtitle = {
                    val scope = when (onlineStatus) {
                        is OnlineStatus.Online -> "global league"
                        OnlineStatus.Connecting -> "connecting…"
                        is OnlineStatus.Error -> "offline"
                        OnlineStatus.Disabled -> "on this device"
                    }
                    Text(if (me != null) "You're #${me.rank} of ${entries.size} · $scope" else "Ranked by risk-adjusted score")
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        if (entries.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { LoadingIndicator() }
            return@Scaffold
        }
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "view") {
                ConnectedToggleGroup(
                    options = LeagueView.entries,
                    selected = view,
                    onSelect = { view = it },
                    label = { it.label },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    showCheck = false,
                )
            }
            item(key = "filter-${view.name}") {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    when (view) {
                        LeagueView.RANKINGS -> FilterChip(
                            selected = humansOnly,
                            onClick = { humansOnly = !humansOnly },
                            label = { Text("Humans only") },
                        )
                        LeagueView.LIVE -> {
                            LiveDot()
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (topTenOnly) "Trades from the top 10" else "Every trade in the league",
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.weight(1f),
                            )
                            FilterChip(selected = topTenOnly, onClick = { topTenOnly = !topTenOnly }, label = { Text("Top 10") })
                        }
                    }
                }
            }
            when (view) {
                LeagueView.RANKINGS -> {
                    if (showPodium) {
                        item(key = "podium") { Podium(ranked.take(3), onSelect, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                    }
                    val rows = if (showPodium) ranked.drop(3) else ranked
                    if (rows.isEmpty() && !showPodium) {
                        item(key = "empty") {
                            Text(
                                "No human traders here yet. AI profiles fill the league until real users arrive.",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(24.dp),
                            )
                        }
                    }
                    items(rows, key = { it.profile.id }) { entry ->
                        LeaderRow(entry, entry.profile.id == selectedId, { onSelect(entry.profile.id) }, Modifier.animateItem())
                    }
                }
                LeagueView.LIVE -> {
                    if (trades.isEmpty()) {
                        item(key = "waiting") {
                            Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                LoadingIndicator()
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    "Waiting for the next trade…",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    items(trades, key = { it.id }) { item ->
                        FeedRow(
                            item = item,
                            now = now,
                            onClick = { onSelect(item.profile.id) },
                            onCopy = if (canCopy(item, account)) ({ onCopy(item) }) else null,
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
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
private fun LeaderRow(entry: LeaderboardEntry, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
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
                    if (entry.isCurrentUser) "You" else entry.profile.displayName,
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
            Spacer(Modifier.height(4.dp))
            TierChip(entry.score.tier, provisional = entry.score.isProvisional)
        }
        Text(entry.score.rating.toString(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
    }
}
