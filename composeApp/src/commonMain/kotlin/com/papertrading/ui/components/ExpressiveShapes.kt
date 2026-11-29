package com.papertrading.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.graphics.shapes.Cubic
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import com.papertrading.domain.Tier
import kotlin.math.max

/** The Material 3 Expressive shape palette used for avatars, badges and decoration. */
object AppShapes {
    val avatarShapes: List<RoundedPolygon> by lazy {
        listOf(
            MaterialShapes.Cookie9Sided,
            MaterialShapes.Sunny,
            MaterialShapes.Clover4Leaf,
            MaterialShapes.SoftBurst,
            MaterialShapes.Cookie6Sided,
            MaterialShapes.Gem,
            MaterialShapes.Flower,
            MaterialShapes.Pentagon,
            MaterialShapes.Puffy,
            MaterialShapes.Arch,
            MaterialShapes.Ghostish,
            MaterialShapes.Cookie12Sided,
        )
    }

    fun avatar(index: Int): RoundedPolygon = avatarShapes[index.mod(avatarShapes.size)]

    fun tier(tier: Tier): RoundedPolygon = when (tier) {
        Tier.BRONZE -> MaterialShapes.Pentagon
        Tier.SILVER -> MaterialShapes.Cookie6Sided
        Tier.GOLD -> MaterialShapes.Sunny
        Tier.PLATINUM -> MaterialShapes.Cookie12Sided
        Tier.DIAMOND -> MaterialShapes.Gem
        Tier.LEGEND -> MaterialShapes.SoftBurst
    }
}

/** Builds a Compose [Path] from shape cubics, scaled from [bounds] into [size]. */
private fun cubicsToPath(cubics: List<Cubic>, bounds: FloatArray, size: Size): Path {
    val path = Path()
    if (cubics.isEmpty()) return path
    val minX = bounds[0]
    val minY = bounds[1]
    val scale = max(bounds[2] - bounds[0], bounds[3] - bounds[1]).takeIf { it > 0f } ?: 1f
    val sx = size.width / scale
    val sy = size.height / scale
    // Centre the shape when its bounds aren't square.
    val ox = (scale - (bounds[2] - bounds[0])) / 2f
    val oy = (scale - (bounds[3] - bounds[1])) / 2f
    fun x(v: Float) = (v - minX + ox) * sx
    fun y(v: Float) = (v - minY + oy) * sy
    path.moveTo(x(cubics.first().anchor0X), y(cubics.first().anchor0Y))
    for (c in cubics) {
        path.cubicTo(x(c.control0X), y(c.control0Y), x(c.control1X), y(c.control1Y), x(c.anchor1X), y(c.anchor1Y))
    }
    path.close()
    return path
}

private fun unionBounds(a: RoundedPolygon, b: RoundedPolygon): FloatArray {
    val ba = a.calculateBounds()
    val bb = b.calculateBounds()
    return floatArrayOf(minOf(ba[0], bb[0]), minOf(ba[1], bb[1]), maxOf(ba[2], bb[2]), maxOf(ba[3], bb[3]))
}

/** A [Shape] for a static [RoundedPolygon]. */
class PolygonShape(private val polygon: RoundedPolygon) : Shape {
    private val bounds = polygon.calculateBounds()
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Generic(cubicsToPath(polygon.cubics, bounds, size))
}

/** A [Shape] that renders [morph] at [progress] (0 = start shape, 1 = end shape). */
class MorphShape(
    private val morph: Morph,
    private val progress: Float,
    private val bounds: FloatArray,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Generic(cubicsToPath(morph.asCubics(progress), bounds, size))
}

@Composable
fun rememberPolygonShape(polygon: RoundedPolygon): Shape = remember(polygon) { PolygonShape(polygon) }

/**
 * Continuously morphs between two expressive shapes while slowly rotating – used as
 * a lively hero / podium backdrop.
 */
@Composable
fun MorphingBlob(
    start: RoundedPolygon,
    end: RoundedPolygon,
    color: Color,
    modifier: Modifier = Modifier,
    periodMillis: Int = 2_600,
    rotate: Boolean = true,
    content: @Composable () -> Unit = {},
) {
    val morph = remember(start, end) { Morph(start, end) }
    val bounds = remember(start, end) { unionBounds(start, end) }
    val transition = rememberInfiniteTransition(label = "blob")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(periodMillis, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "morph",
    )
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(periodMillis * 6, easing = LinearEasing)),
        label = "rotation",
    )
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer { if (rotate) rotationZ = rotation }
                .clip(MorphShape(morph, progress, bounds))
                .background(color),
        )
        content()
    }
}

/** A shape morphing from [start] to [end] at [progress] (0..1, may overshoot slightly with springs). */
@Composable
fun rememberMorphShape(start: RoundedPolygon, end: RoundedPolygon, progress: Float): Shape {
    val morph = remember(start, end) { Morph(start, end) }
    val bounds = remember(start, end) { unionBounds(start, end) }
    return MorphShape(morph, progress.coerceIn(0f, 1f), bounds)
}
