package com.papertrading.ui.components

import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Constraints
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.animation.AnimatedContent
import androidx.compose.ui.draw.alpha
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.papertrading.domain.Avatar
import com.papertrading.domain.RiskRewardScore
import com.papertrading.domain.Sector
import com.papertrading.domain.Tier
import com.papertrading.ui.theme.AppTheme
import com.papertrading.ui.theme.color
import com.papertrading.ui.theme.containerColor
import com.papertrading.util.formatPercent

/** Container colour for an avatar hue that adapts to light / dark themes. */
@Composable
fun avatarColor(hue: Float): Color =
    Color.hsl(hue.mod(360f), saturation = 0.55f, lightness = if (AppTheme.isDark) 0.32f else 0.82f)

/** A trader's emoji avatar clipped to one of the Material expressive shapes. */
@Composable
fun TraderAvatar(avatar: Avatar, size: Dp, modifier: Modifier = Modifier) {
    val shape = rememberPolygonShape(AppShapes.avatar(avatar.shape))
    Box(
        modifier.size(size).clip(shape).background(avatarColor(avatar.hue)),
        contentAlignment = Alignment.Center,
    ) {
        Text(avatar.emoji, fontSize = (size.value * 0.45f).sp)
    }
}

private fun Sector.hue(): Float = when (this) {
    Sector.TECH -> 210f
    Sector.HEALTH -> 340f
    Sector.ENERGY -> 40f
    Sector.FINANCE -> 150f
    Sector.CONSUMER -> 280f
    Sector.INDUSTRIAL -> 190f
    Sector.FUNDS -> 100f
    Sector.OTHER -> 0f
}

/** Rounded ticker monogram tinted by sector. */
@Composable
fun TickerBadge(symbol: String, sector: Sector, modifier: Modifier = Modifier, size: Dp = 48.dp) {
    val dark = AppTheme.isDark
    val hue = sector.hue()
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.32f))
            .background(Color.hsl(hue, 0.5f, if (dark) 0.28f else 0.88f)),
        contentAlignment = Alignment.Center,
    ) {
        val style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Black, letterSpacing = 0.sp, fontSize = (size.value * 0.26f).sp)
        Text(
            symbol.take(4),
            style = style,
            color = Color.hsl(hue, 0.6f, if (dark) 0.85f else 0.25f),
            maxLines = 1,
            softWrap = false,
            autoSize = fitting(style, minScale = 0.4f),
            modifier = Modifier.padding(horizontal = size * 0.06f),
        )
    }
}

/** Pill showing a signed percentage with gain / loss colouring. */
@Composable
fun ChangePill(change: Double, modifier: Modifier = Modifier, large: Boolean = false) {
    val colors = AppTheme.marketColors
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = colors.containerForChange(change),
        contentColor = colors.onContainerForChange(change),
    ) {
        Row(
            Modifier.padding(horizontal = if (large) 12.dp else 8.dp, vertical = if (large) 6.dp else 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (change < 0) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward,
                contentDescription = null,
                modifier = Modifier.size(if (large) 18.dp else 14.dp),
            )
            Spacer(Modifier.width(2.dp))
            Text(
                change.formatPercent(showSign = false),
                style = if (large) MaterialTheme.typography.titleSmall else MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/** Expressive tier badge: the tier's shape filled with its metal colour. */
@Composable
fun TierBadge(tier: Tier, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val dark = AppTheme.isDark
    val shape = rememberPolygonShape(AppShapes.tier(tier))
    Box(
        modifier.size(size).clip(shape).background(tier.containerColor(dark)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            tier.label.first().toString(),
            color = tier.color(dark),
            fontWeight = FontWeight.Black,
            fontSize = (size.value * 0.42f).sp,
        )
    }
}

@Composable
fun TierChip(tier: Tier, modifier: Modifier = Modifier, provisional: Boolean = false) {
    val dark = AppTheme.isDark
    Surface(modifier, shape = CircleShape, color = tier.containerColor(dark), contentColor = tier.color(dark)) {
        Text(
            if (provisional) "Placement" else tier.label,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** Labelled 0..100 meter using the expressive wavy progress indicator. */
@Composable
fun ScoreMeter(
    label: String,
    value: Int,
    color: Color,
    modifier: Modifier = Modifier,
    caption: String? = null,
) {
    val animated by animateFloatAsState(value / 100f, MaterialTheme.motionScheme.slowSpatialSpec(), label = "meter")
    Column(modifier) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Text(value.toString(), style = MaterialTheme.typography.titleMedium, color = color, fontWeight = FontWeight.Black)
        }
        Spacer(Modifier.height(6.dp))
        LinearWavyProgressIndicator(
            progress = { animated },
            modifier = Modifier.fillMaxWidth(),
            color = color,
            trackColor = color.copy(alpha = 0.18f),
        )
        if (caption != null) {
            Spacer(Modifier.height(4.dp))
            Text(caption, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Two thin bars: reward (gain colour) over risk (risk colour). Compact enough for list rows. */
@Composable
fun MiniRiskReward(score: RiskRewardScore, modifier: Modifier = Modifier) {
    val market = AppTheme.marketColors
    Column(modifier.width(64.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        MiniBar(score.reward / 100f, market.gain)
        MiniBar(score.risk / 100f, market.risk)
    }
}

@Composable
private fun MiniBar(fraction: Float, color: Color) {
    val animated by animateFloatAsState(fraction.coerceIn(0f, 1f), MaterialTheme.motionScheme.defaultSpatialSpec(), label = "bar")
    Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(color.copy(alpha = 0.18f))) {
        Box(Modifier.fillMaxWidth(animated).height(6.dp).clip(CircleShape).background(color))
    }
}

/** Circular gauge for the 0..1000 rating, with the tier colour and an animated sweep. */
@Composable
fun RatingDial(score: RiskRewardScore, modifier: Modifier = Modifier, size: Dp = 156.dp) {
    val tierColor = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val sweep by animateFloatAsState(score.rating / 1000f, MaterialTheme.motionScheme.slowSpatialSpec(), label = "dial")
    val shownRating by animateIntAsState(score.rating, label = "rating")
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 14.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(track, 135f, 270f, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            drawArc(tierColor, 135f, 270f * sweep, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                shownRating.toString(),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Black,
            )
            Text(
                if (score.isProvisional) "Placement" else "career rating",
                style = MaterialTheme.typography.labelLarge,
                color = tierColor,
            )
        }
    }
}

/** Small stat block: label above a bold value. */
@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier, valueColor: Color = Color.Unspecified) {
    Surface(modifier, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            // Labels may take two lines at large text sizes rather than truncating to "Week…".
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                autoSize = fitting(MaterialTheme.typography.labelMedium, minScale = 0.8f),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                value,
                style = MaterialTheme.typography.titleMedium,
                color = valueColor,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                autoSize = fitting(MaterialTheme.typography.titleMedium, minScale = 0.6f),
            )
        }
    }
}

/** Text that rolls vertically when its value changes – used for live prices and balances. */
@Composable
fun RollingText(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = Color.Unspecified, increasing: Boolean = true) {
    AnimatedContent(
        targetState = text,
        // Clip so the outgoing value slides out of view instead of overlapping the new one.
        modifier = modifier.clipToBounds(),
        transitionSpec = {
            val direction = if (increasing) 1 else -1
            // Full-height slides inside the clip: the old value leaves completely before the new one
            // settles, like a ticker, instead of the two overlapping mid-way.
            slideInVertically { it * direction } togetherWith slideOutVertically { -it * direction }
        },
        label = "rolling",
    ) { value ->
        // Large balances and prices shrink to fit instead of being clipped at big text sizes.
        Text(value, style = style, color = color, maxLines = 1, softWrap = false, autoSize = fitting(style))
    }
}

/**
 * Auto-size that keeps [style]'s size when it fits and shrinks it (down to [minScale]) when it
 * doesn't, so big numbers and single words never clip or break mid-word at large font scales.
 */
fun fitting(style: TextStyle, minScale: Float = 0.5f): TextAutoSize =
    WordSafeAutoSize(min = style.fontSize * minScale, max = style.fontSize)

/**
 * Picks the largest size from [max] down to [min] at which the text neither overflows nor breaks
 * inside a word. Compose's own step-based auto-size accepts "Alexan/dria" as a fit when two lines
 * are allowed; this one keeps shrinking until every line ends at a word boundary.
 */
private data class WordSafeAutoSize(val min: TextUnit, val max: TextUnit) : TextAutoSize {
    override fun TextAutoSizeLayoutScope.getFontSize(constraints: Constraints, text: AnnotatedString): TextUnit {
        var size = max.value
        while (size > min.value) {
            val layout = performLayout(constraints, text, size.sp)
            if (!layout.hasVisualOverflow && layout.breaksBetweenWords(text.text)) return size.sp
            size -= 1f
        }
        return min
    }
}

private fun TextLayoutResult.breaksBetweenWords(text: String): Boolean = (0 until lineCount - 1).all { line ->
    val end = getLineEnd(line)
    end >= text.length || text[end - 1].isWhitespace() || text[end].isWhitespace() || text[end - 1] in "-/·"
}

/** True when the user's font scale is large enough that side-by-side layouts should stack. */
@Composable
@ReadOnlyComposable
fun isLargeText(): Boolean = LocalDensity.current.fontScale >= 1.3f

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, action: @Composable (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        action?.invoke()
    }
}

/** Pulsing dot that signals live data. */
@Composable
fun LiveDot() {
    val transition = rememberInfiniteTransition(label = "live")
    val alpha by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "pulse",
    )
    Box(
        Modifier
            .size(8.dp)
            .alpha(alpha)
            .clip(CircleShape)
            .background(AppTheme.marketColors.gain),
    )
}

/** Clear marker for AI-controlled league traders. */
@Composable
fun AiBadge(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.SmartToy, contentDescription = null, modifier = Modifier.size(12.dp))
            Spacer(Modifier.width(3.dp))
            Text("AI", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        }
    }
}
