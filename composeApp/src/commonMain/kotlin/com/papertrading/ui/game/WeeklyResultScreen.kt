package com.papertrading.ui.game

import com.papertrading.ui.components.fitting
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.heightIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.papertrading.PlatformBackHandler
import com.papertrading.domain.LeagueResult
import com.papertrading.domain.LeagueRules
import com.papertrading.domain.Progression
import com.papertrading.domain.Tier
import com.papertrading.domain.WeekOutcome
import com.papertrading.domain.WeeklyResultCopy
import com.papertrading.ui.components.AppShapes
import com.papertrading.ui.components.MorphingBlob
import com.papertrading.ui.components.SectionCard
import com.papertrading.ui.components.rememberMorphShape
import com.papertrading.ui.theme.AppTheme
import com.papertrading.ui.theme.color
import com.papertrading.ui.theme.containerColor
import com.papertrading.util.formatPercent
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Full-screen weekly league result, shown on the first app entry after a week settles (from any
 * entry point: launch, notification, resume). Choreographed reveal:
 * 1. the backdrop washes from the old league's colour to the new one;
 * 2. the league badge morphs from the old league's shape into the new one with a bouncy scale;
 * 3. the rank counts down from last place to your finish;
 * 4. a ladder of the whole group shows the zones, with your marker gliding to your spot;
 * 5. the headline, the trading power you gained or lost, and the call to action land in sequence.
 * Promotions rain confetti.
 */
@Composable
fun WeeklyResultScreen(
    result: LeagueResult,
    weeksSettled: Int,
    onContinue: () -> Unit,
    onViewLeague: () -> Unit,
) {
    PlatformBackHandler(enabled = true) { onContinue() }
    val dark = AppTheme.isDark
    val from = result.league
    val to = result.newLeague
    val promoted = result.outcome == WeekOutcome.PROMOTED

    var stage by remember { mutableIntStateOf(0) }
    val morph = remember { Animatable(0f) }
    val badgeScale = remember { Animatable(0.4f) }
    LaunchedEffect(result.week) {
        launch { badgeScale.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessLow)) }
        delay(350)
        stage = 1 // Backdrop + rank countdown.
        delay(450)
        if (from != to) morph.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessVeryLow))
        stage = 2 // Headline.
        delay(250)
        stage = 3 // Ladder.
        delay(350)
        stage = 4 // Stats and power.
        delay(300)
        stage = 5 // Actions.
    }

    val backdrop by animateColorAsState(
        if (stage >= 1) to.containerColor(dark) else from.containerColor(dark),
        tween(900),
        label = "backdrop",
    )
    val shownRank by animateIntAsState(
        if (stage >= 1) result.rank else result.groupSize,
        tween(1100),
        label = "rank",
    )

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(backdrop, MaterialTheme.colorScheme.surface)))
            // Swallow taps so nothing underneath the overlay reacts.
            .clickable(interactionSource = null, indication = null) {},
    ) {
        if (promoted && stage >= 2) Confetti(listOf(to.color(dark), AppTheme.marketColors.gain, MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.primary))

        val surface = MaterialTheme.colorScheme.surface
        val density = LocalDensity.current
        var actionsHeight by remember { mutableStateOf(ACTIONS_HEIGHT) }
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(top = 16.dp, bottom = actionsHeight),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)) {
                Text(
                    "WEEKLY RESULTS",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 2.sp,
                    maxLines = 1,
                    softWrap = false,
                    autoSize = fitting(MaterialTheme.typography.labelLarge, minScale = 0.6f),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
            if (weeksSettled > 1) {
                Spacer(Modifier.height(6.dp))
                Text(
                    if (weeksSettled == 2) "1 more week settled while you were away" else "${weeksSettled - 1} more weeks settled while you were away",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(16.dp))

            // Hero: rotating halo + morphing league badge.
            Box(Modifier.size(230.dp), contentAlignment = Alignment.Center) {
                MorphingBlob(
                    start = MaterialShapes.Cookie12Sided,
                    end = MaterialShapes.SoftBurst,
                    color = to.color(dark).copy(alpha = 0.22f),
                    modifier = Modifier.size(230.dp),
                    periodMillis = 2_200,
                )
                val badgeShape = rememberMorphShape(AppShapes.tier(from), AppShapes.tier(to), morph.value)
                Box(
                    Modifier
                        .size(136.dp)
                        .graphicsLayer {
                            scaleX = badgeScale.value
                            scaleY = badgeScale.value
                        }
                        .clip(badgeShape)
                        .background(lerp(from.containerColor(dark), to.containerColor(dark), morph.value.coerceIn(0f, 1f))),
                    contentAlignment = Alignment.Center,
                ) {
                    val league = if (morph.value < 0.5f) from else to
                    Text(league.label.first().toString(), fontSize = 64.sp, fontWeight = FontWeight.Black, color = league.color(dark))
                }
            }

            Reveal(stage >= 2) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val headline = WeeklyResultCopy.headline(result)
                    val headlineStyle = if (headline.length <= 10) MaterialTheme.typography.displayLarge else MaterialTheme.typography.displayMedium
                    Text(
                        headline,
                        style = headlineStyle,
                        // One word ("Demoted") stays on one line, shrinking rather than breaking mid-word.
                        maxLines = if (' ' in headline) 2 else 1,
                        softWrap = ' ' in headline,
                        autoSize = fitting(headlineStyle, minScale = 0.45f),
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        when (result.outcome) {
                            WeekOutcome.PROMOTED -> "Welcome to the ${to.leagueName}"
                            WeekOutcome.DEMOTED -> "Back to the ${to.leagueName}. Climb again this week"
                            WeekOutcome.STAYED -> "You stay in the ${to.leagueName}"
                        },
                        style = MaterialTheme.typography.titleLarge,
                        color = to.color(dark),
                        textAlign = TextAlign.Center,
                    )
                }
            }
            Spacer(Modifier.height(20.dp))

            // Rank countdown.
            Row(verticalAlignment = Alignment.Bottom) {
                Text("#$shownRank", style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Black)
                Text(
                    " of ${result.groupSize}",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }

            Reveal(stage >= 3) {
                ZoneLadder(result, Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(vertical = 12.dp))
            }

            Reveal(stage >= 4) {
                Column(Modifier.widthIn(max = 460.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        ResultStat("Weekly score", if (result.weeklyScore > 0) "${result.weeklyScore}" else "—", Modifier.weight(1f))
                        ResultStat(
                            "Weekly return",
                            result.weeklyReturn.formatPercent(1),
                            Modifier.weight(1f),
                            AppTheme.marketColors.forChange(result.weeklyReturn),
                        )
                    }
                    Text(
                        WeeklyResultCopy.summary(result),
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SectionCard(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        val power = Progression.powerFor(to)
                        when (result.outcome) {
                            WeekOutcome.PROMOTED -> {
                                Text("Trading power unlocked", style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.height(4.dp))
                                PerksList(power, Progression.powerFor(from))
                            }
                            WeekOutcome.DEMOTED -> {
                                Text("Your trading power now", style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.height(4.dp))
                                PerksList(power)
                            }
                            WeekOutcome.STAYED -> {
                                Text("This week's goal", style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.height(4.dp))
                                val next = to.next
                                Text(
                                    if (next != null) {
                                        "Finish in the top ${LeagueRules.PROMOTED_PER_GROUP} to reach the ${next.leagueName}: " +
                                            nextUnlockSummary(power, Progression.powerFor(next))
                                    } else {
                                        "You're at the top. Stay in the top ${LeagueRules.GROUP_SIZE - LeagueRules.DEMOTED_PER_GROUP} to keep your Legend status."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
            // Pinned actions over a gradient scrim, so content scrolls softly underneath them.
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    // The actions grow with the font size; leave exactly that much room under the content.
                    .onSizeChanged { actionsHeight = with(density) { it.height.toDp() }.coerceAtLeast(ACTIONS_HEIGHT) },
            ) {
            Reveal(stage >= 5) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(0f to surface.copy(alpha = 0f), 0.45f to surface, 1f to surface))
                        .padding(start = 24.dp, end = 24.dp, top = 56.dp, bottom = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(Modifier.widthIn(max = 460.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Button(
                        onClick = onContinue,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
                    ) {
                        Text(
                            "Start the new week",
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            softWrap = false,
                            autoSize = fitting(MaterialTheme.typography.titleLarge, minScale = 0.6f),
                        )
                    }
                    TextButton(onClick = onViewLeague) { Text("See the ${to.leagueName}") }
                    }
                }
            }
            }
        }
    }
}

/** Minimum room left under the scrolling content so its end can scroll clear of the pinned actions. */
private val ACTIONS_HEIGHT = 168.dp

@Composable
private fun Reveal(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(350)) +
            slideInVertically(spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessLow)) { it / 3 } +
            scaleIn(spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessLow), initialScale = 0.92f),
    ) { content() }
}

@Composable
private fun ResultStat(label: String, value: String, modifier: Modifier = Modifier, valueColor: Color = Color.Unspecified) {
    Surface(modifier, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                value,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Black,
                color = valueColor,
                maxLines = 1,
                softWrap = false,
                autoSize = fitting(MaterialTheme.typography.headlineMedium, minScale = 0.5f),
            )
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * The whole group as a ladder of dots: promotion zone in the gain colour, demotion zone in the
 * loss colour. Your marker glides from last place to where you finished.
 */
@Composable
private fun ZoneLadder(result: LeagueResult, modifier: Modifier = Modifier) {
    val market = AppTheme.marketColors
    val neutral = MaterialTheme.colorScheme.outlineVariant
    val ring = MaterialTheme.colorScheme.onSurface
    val size = result.groupSize.coerceAtLeast(1)
    val marker = remember { Animatable((size - 1).toFloat()) }
    LaunchedEffect(result.week) {
        marker.animateTo((result.rank - 1).toFloat(), spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessVeryLow))
    }
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().height(36.dp)) {
            val gap = this.size.width / size
            val radius = (gap * 0.32f).coerceAtMost(6.dp.toPx())
            val cy = this.size.height / 2
            for (i in 0 until size) {
                val rank = i + 1
                val color = when {
                    LeagueRules.inPromotionZone(rank, result.league) -> market.gain
                    LeagueRules.inDemotionZone(rank, size, result.league) -> market.loss
                    else -> neutral
                }
                drawCircle(color, radius, Offset(gap * (i + 0.5f), cy))
            }
            val x = gap * (marker.value + 0.5f)
            drawCircle(ring, radius * 2.2f, Offset(x, cy), style = Stroke(width = 3.dp.toPx()))
        }
        Row(Modifier.fillMaxWidth()) {
            Text("#1", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            if (result.league.next != null) {
                Text("↑ top ${LeagueRules.PROMOTED_PER_GROUP}", style = MaterialTheme.typography.labelSmall, color = market.gain)
                Spacer(Modifier.width(12.dp))
            }
            if (result.league.previous != null) {
                Text("bottom ${LeagueRules.DEMOTED_PER_GROUP} ↓", style = MaterialTheme.typography.labelSmall, color = market.loss)
                Spacer(Modifier.width(12.dp))
            }
            Text("#$size", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private class ConfettiPiece(val x: Float, val delay: Float, val speed: Float, val sway: Float, val spin: Float, val color: Int, val wide: Boolean)

/** Falling expressive confetti for promotions. */
@Composable
private fun Confetti(colors: List<Color>) {
    val pieces = remember {
        val rnd = Random(7)
        List(90) {
            ConfettiPiece(
                x = rnd.nextFloat(),
                delay = rnd.nextFloat() * 1.2f,
                speed = 0.18f + rnd.nextFloat() * 0.25f,
                sway = 10f + rnd.nextFloat() * 24f,
                spin = 90f + rnd.nextFloat() * 360f,
                color = rnd.nextInt(colors.size),
                wide = rnd.nextBoolean(),
            )
        }
    }
    val time by produceState(0f) {
        val start = withFrameNanos { it }
        while (value < 6f) {
            withFrameNanos { value = (it - start) / 1_000_000_000f }
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        pieces.forEach { p ->
            val t = time - p.delay
            if (t < 0) return@forEach
            val y = -20f + t * p.speed * h
            if (y > h + 20) return@forEach
            val x = p.x * w + sin((t * 2 * PI).toFloat()) * p.sway
            val alpha = (1f - ((time - 4.5f) / 1.5f).coerceIn(0f, 1f))
            val pieceSize = if (p.wide) Size(14f, 7f) else Size(9f, 9f)
            rotate(t * p.spin, pivot = Offset(x, y)) {
                drawRect(colors[p.color].copy(alpha = alpha), topLeft = Offset(x - pieceSize.width / 2, y - pieceSize.height / 2), size = pieceSize)
            }
        }
    }
}
