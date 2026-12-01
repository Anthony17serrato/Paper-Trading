package com.papertrading.ui.leaderboard

import com.papertrading.domain.WeeklyScoreCopy
import com.papertrading.LocalAnalytics
import com.papertrading.AnalyticsEvent
import com.papertrading.ui.components.LocalOnline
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
import com.papertrading.util.formatPercent
import com.papertrading.util.formatCountdown
import com.papertrading.ui.live.copyState
import com.papertrading.ui.components.TierBadge
import com.papertrading.ui.components.SectionCard
import com.papertrading.domain.Tier
import com.papertrading.domain.LeagueRules
import com.papertrading.data.LeagueZone
import com.papertrading.data.LeagueGroup
import androidx.compose.runtime.produceState
import androidx.compose.foundation.lazy.LazyRow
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
import com.papertrading.ui.live.rememberNow
import com.papertrading.ui.theme.AppTheme
import com.papertrading.ui.theme.color
import com.papertrading.ui.theme.containerColor

/** League tab views: this week's group, the all-time board, and live trades. */
enum class LeagueView(val label: String) { WEEKLY("My league"), ALL_TIME("All-time"), LIVE("Live") }

/**
 * League tab: your weekly league (and any other league to browse), the all-time board, and live
 * trades. Side-by-side with the trader's page on wide windows; push/pop on phones.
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
    val myGroup by graph.leaderboard.myGroup.collectAsState()
    var browsing by rememberSaveable { mutableStateOf<Tier?>(null) }
    val analytics = LocalAnalytics.current
    val browsedGroup by produceState<LeagueGroup?>(null, browsing) {
        val league = browsing ?: return@produceState
        graph.leaderboard.browse(league).collect { value = it }
    }
    val motion = MaterialTheme.motionScheme

    // Find a trader wherever they were tapped: all-time board first (career rank), then groups.
    fun find(id: String?): LeaderboardEntry? = id?.let { traderId ->
        entries.firstOrNull { it.profile.id == traderId }
            ?: myGroup?.members?.firstOrNull { it.profile.id == traderId }
            ?: browsedGroup?.members?.firstOrNull { it.profile.id == traderId }
    }

    val list: @Composable (String?, Modifier) -> Unit = { selectedId, modifier ->
        LeagueList(
            graph = graph,
            account = account,
            entries = entries,
            myGroup = myGroup,
            browsing = browsing,
            browsedGroup = browsedGroup,
            onBrowse = { league ->
                browsing = league
                league?.let { analytics.log(AnalyticsEvent.LEAGUE_BROWSED, mapOf("league" to it.name.lowercase())) }
            },
            selectedId = selectedId,
            onSelect = onSelect,
            onCopy = onCopy,
            modifier = modifier,
        )
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val twoPane = maxWidth >= 760.dp
        if (twoPane) {
            val listWidth = (maxWidth * 0.45f).coerceIn(360.dp, 520.dp)
            val selected = find(selectedTraderId) ?: myGroup?.members?.firstOrNull()
            Row(Modifier.fillMaxSize()) {
                list(selected?.profile?.id, Modifier.width(listWidth).fillMaxHeight())
                Box(Modifier.weight(1f).fillMaxHeight().padding(top = 8.dp, end = 8.dp, bottom = 8.dp)) {
                    AnimatedContent(
                        targetState = selected?.profile?.id,
                        transitionSpec = { fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) },
                        label = "trader",
                    ) { id ->
                        find(id)?.let {
                            TraderDetail(it, onBack = null, modifier = Modifier.clip(MaterialTheme.shapes.extraLarge))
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
                val entry = find(id)
                if (entry == null) {
                    list(null, Modifier.fillMaxSize())
                } else {
                    TraderDetail(entry, onBack = { onSelect(null) })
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
    myGroup: LeagueGroup?,
    browsing: Tier?,
    browsedGroup: LeagueGroup?,
    onBrowse: (Tier?) -> Unit,
    selectedId: String?,
    onSelect: (String) -> Unit,
    onCopy: (FeedItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    var view by rememberSaveable { mutableStateOf(LeagueView.WEEKLY) }
    var humansOnly by rememberSaveable { mutableStateOf(false) }
    val feed by graph.leaderboard.feed.collectAsState()
    val now by rememberNow()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val onlineStatus by graph.online.status.collectAsState()
    val shownLeague = browsing ?: account.league
    val group = if (browsing == null || browsing == account.league) myGroup else browsedGroup

    val ranked = entries.filter { !humansOnly || !it.profile.isAi }
    val showPodium = !humansOnly && ranked.size >= 3

    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = ScreenInsets,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(account.league.leagueName) },
                subtitle = {
                    val scope = when (onlineStatus) {
                        is OnlineStatus.Online -> "online"
                        OnlineStatus.Connecting -> "connecting…"
                        is OnlineStatus.Error -> "offline"
                        OnlineStatus.Disabled -> "on this device"
                    }
                    val me = myGroup?.me
                    Text(
                        if (me != null) "#${me.rank} of ${myGroup.size} · ends in ${formatCountdown(myGroup.endsAt - now)}"
                        else "Weekly leagues · $scope",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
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
            when (view) {
                LeagueView.WEEKLY -> {
                    item(key = "picker") {
                        LeaguePicker(selected = shownLeague, mine = account.league, onSelect = { onBrowse(if (it == account.league) null else it) })
                    }
                    item(key = "header-${shownLeague.name}") {
                        LeagueHeader(shownLeague, group, isMine = shownLeague == account.league, now = now)
                    }
                    if (group == null || group.league != shownLeague) {
                        item(key = "loading") {
                            Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
                        }
                    } else {
                        group.members.forEach { entry ->
                            val zone = group.zone(entry.rank)
                            if (entry.rank == LeagueRules.PROMOTED_PER_GROUP + 1 && group.league.next != null) {
                                item(key = "promo-line") { ZoneDivider("Promotion zone ↑", AppTheme.marketColors.gain) }
                            }
                            if (entry.rank == group.size - LeagueRules.DEMOTED_PER_GROUP + 1 && zone == LeagueZone.DEMOTION) {
                                item(key = "demo-line") { ZoneDivider("Demotion zone ↓", AppTheme.marketColors.loss) }
                            }
                            item(key = "w-" + entry.profile.id) {
                                WeeklyRow(entry, zone, entry.profile.id == selectedId, { onSelect(entry.profile.id) }, Modifier.animateItem())
                            }
                        }
                    }
                }
                LeagueView.ALL_TIME -> {
                    item(key = "all-time-filter") {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Career rating across every league",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            FilterChip(selected = humansOnly, onClick = { humansOnly = !humansOnly }, label = { Text("Humans only") })
                        }
                    }
                    if (entries.isEmpty()) {
                        item(key = "loading") {
                            Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
                        }
                    }
                    if (showPodium) {
                        item(key = "podium") { Podium(ranked.take(3), onSelect, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                    }
                    val rows = if (showPodium) ranked.drop(3) else ranked
                    if (rows.isEmpty() && !showPodium && entries.isNotEmpty()) {
                        item(key = "empty") {
                            Text(
                                "No human traders here yet. AI profiles fill the league until real users arrive.",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(24.dp),
                            )
                        }
                    }
                    items(rows, key = { "a-" + it.profile.id }) { entry ->
                        LeaderRow(entry, entry.profile.id == selectedId, { onSelect(entry.profile.id) }, Modifier.animateItem())
                    }
                }
                LeagueView.LIVE -> {
                    item(key = "live-caption") {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            LiveDot()
                            Spacer(Modifier.width(8.dp))
                            Text("Trades in your league, ranked", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    if (feed.isEmpty()) {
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
                    items(feed, key = { it.id }) { item ->
                        FeedRow(
                            item = item,
                            now = now,
                            onClick = { onSelect(item.profile.id) },
                            copy = copyState(item, account, LocalOnline.current),
                            onCopy = { onCopy(item) },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }
        }
    }
}

/** Six league badges; tap one to browse it. Yours is marked. */
@Composable
private fun LeaguePicker(selected: Tier, mine: Tier, onSelect: (Tier) -> Unit) {
    val dark = AppTheme.isDark
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(Tier.entries) { league ->
            val isSelected = league == selected
            Column(
                Modifier
                    .clip(MaterialTheme.shapes.large)
                    .background(if (isSelected) league.containerColor(dark) else Color.Transparent)
                    .clickable { onSelect(league) }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                TierBadge(league, size = if (isSelected) 44.dp else 36.dp)
                Spacer(Modifier.height(4.dp))
                Text(league.label, style = MaterialTheme.typography.labelMedium, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal)
                Text(
                    if (league == mine) "You" else " ",
                    style = MaterialTheme.typography.labelSmall,
                    color = league.color(dark),
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

/** Rules and countdown for the shown league; your standing when it's yours. */
@Composable
private fun LeagueHeader(league: Tier, group: LeagueGroup?, isMine: Boolean, now: Long) {
    val market = AppTheme.marketColors
    SectionCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp), padding = 16.dp) {
        Text(league.leagueName, style = MaterialTheme.typography.titleLarge)
        val rules = buildList {
            if (league.next != null) add("Top ${LeagueRules.PROMOTED_PER_GROUP} move up")
            if (league.previous != null) add("bottom ${LeagueRules.DEMOTED_PER_GROUP} move down")
            add("Friday after the close")
        }.joinToString(" · ")
        Text(rules, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val me = group?.me
        if (isMine && group != null && me != null) {
            Spacer(Modifier.height(10.dp))
            val zone = group.zone(me.rank)
            val (text, color) = when {
                !me.weekly.eligible -> WeeklyScoreCopy.sellsNeeded(me.weekly.closedTrades) to MaterialTheme.colorScheme.onSurfaceVariant
                zone == LeagueZone.PROMOTION -> "You're in the promotion zone: on track for ${league.next?.leagueName}" to market.gain
                zone == LeagueZone.DEMOTION -> "You're in the demotion zone: climb to stay in ${league.leagueName}" to market.loss
                else -> "Safe for now. Top ${LeagueRules.PROMOTED_PER_GROUP} move up" to MaterialTheme.colorScheme.onSurface
            }
            Text(text, style = MaterialTheme.typography.titleSmall, color = color)
            Text(
                "Ends in ${formatCountdown(group.endsAt - now)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (!isMine) {
            Spacer(Modifier.height(6.dp))
            Text("Browsing", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ZoneDivider(label: String, color: Color) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).height(1.dp).background(color.copy(alpha = 0.5f)))
        Text(label, style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp))
        Box(Modifier.weight(1f).height(1.dp).background(color.copy(alpha = 0.5f)))
    }
}

/** A row in a weekly group: rank, player, this week's return and weekly score. */
@Composable
private fun WeeklyRow(entry: LeaderboardEntry, zone: LeagueZone, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val market = AppTheme.marketColors
    val background = when {
        entry.isCurrentUser -> MaterialTheme.colorScheme.primaryContainer
        selected -> MaterialTheme.colorScheme.secondaryContainer
        else -> Color.Transparent
    }
    val rankColor = when (zone) {
        LeagueZone.PROMOTION -> market.gain
        LeagueZone.DEMOTION -> market.loss
        LeagueZone.SAFE -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .clip(MaterialTheme.shapes.large)
            .background(background)
            .clickable(onClick = onClick)
            // More room on the end: the score sits against the highlight's rounded edge.
            .padding(start = 8.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "${entry.rank}",
            style = MaterialTheme.typography.titleMedium,
            color = rankColor,
            fontWeight = FontWeight.Bold,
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
            Text(
                if (entry.weekly.eligible) "${entry.weekly.weeklyReturn.formatPercent(1)} this week · ${entry.weekly.closedTrades} trades"
                else WeeklyScoreCopy.progress(entry.weekly.closedTrades),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                if (entry.weekly.eligible) entry.weekly.points.toString() else "—",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Black,
            )
            Text("pts", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            val tierColor = entry.league.color(dark)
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
                            color = entry.league.containerColor(dark),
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
            // More room on the end: the score sits against the highlight's rounded edge.
            .padding(start = 8.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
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
            TierChip(entry.league)
        }
        Text(entry.score.rating.toString(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
    }
}
