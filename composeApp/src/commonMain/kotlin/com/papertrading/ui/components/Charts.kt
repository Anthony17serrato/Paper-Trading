package com.papertrading.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

/** Builds a smooth-ish polyline path through [values] scaled into the draw area. */
private fun DrawScope.linePath(values: List<Double>, min: Double, max: Double, verticalPadding: Float): Path {
    val path = Path()
    if (values.size < 2) return path
    val range = (max - min).takeIf { it > 1e-9 } ?: 1.0
    val usableHeight = size.height - verticalPadding * 2
    val stepX = size.width / (values.size - 1)
    values.forEachIndexed { i, v ->
        val x = i * stepX
        val y = verticalPadding + (usableHeight * (1 - (v - min) / range)).toFloat()
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    return path
}

/** Compact trend line for list rows. */
@Composable
fun Sparkline(
    values: List<Double>,
    color: Color,
    modifier: Modifier = Modifier,
    fill: Boolean = true,
    strokeWidth: Float = 2.5f,
) {
    Canvas(modifier) {
        if (values.size < 2) return@Canvas
        val min = values.min()
        val max = values.max()
        val line = linePath(values, min, max, verticalPadding = strokeWidth)
        if (fill) {
            val area = Path().apply {
                addPath(line)
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            }
            drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.28f), color.copy(alpha = 0f))))
        }
        drawPath(line, color, style = Stroke(width = strokeWidth.dp.toPx() / 2, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/**
 * Large interactive line chart with gradient fill, reveal animation, a dashed baseline and
 * drag-to-scrub. [onScrub] receives the scrubbed index, or `null` when the finger lifts.
 */
@Composable
fun LineChart(
    values: List<Double>,
    color: Color,
    modifier: Modifier = Modifier,
    baseline: Double? = null,
    onScrub: (Int?) -> Unit = {},
) {
    val reveal = remember { Animatable(0f) }
    val spec = MaterialTheme.motionScheme.slowEffectsSpec<Float>()
    LaunchedEffect(Unit) { reveal.animateTo(1f, spec) }

    var scrubX by remember { mutableStateOf<Float?>(null) }
    val currentOnScrub by rememberUpdatedState(onScrub)
    val outline = MaterialTheme.colorScheme.outlineVariant
    val markerRing = MaterialTheme.colorScheme.surface
    val count = values.size

    fun indexFor(x: Float, width: Float): Int =
        if (count < 2 || width <= 0f) 0 else ((x / width) * (count - 1)).roundToInt().coerceIn(0, count - 1)

    Canvas(
        modifier.pointerInput(count) {
            // Scrub on press or horizontal drag; let vertical drags fall through to scrolling parents.
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val width = size.width.toFloat()
                scrubX = down.position.x
                currentOnScrub(indexFor(down.position.x, width))
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed || change.isConsumed) break
                    val x = change.position.x.coerceIn(0f, width)
                    scrubX = x
                    currentOnScrub(indexFor(x, width))
                    val delta = change.positionChange()
                    if (abs(delta.x) > abs(delta.y)) change.consume()
                }
                scrubX = null
                currentOnScrub(null)
            }
        },
    ) {
        if (count < 2) return@Canvas
        val pad = 12.dp.toPx()
        var min = values.min()
        var max = values.max()
        if (baseline != null) {
            min = minOf(min, baseline)
            max = maxOf(max, baseline)
        }
        val range = (max - min).takeIf { it > 1e-9 } ?: 1.0
        val line = linePath(values, min, max, pad)

        clipRect(right = size.width * reveal.value) {
            val area = Path().apply {
                addPath(line)
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            }
            drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.32f), color.copy(alpha = 0.0f))))
            drawPath(line, color, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }

        if (baseline != null) {
            val y = pad + ((size.height - pad * 2) * (1 - (baseline - min) / range)).toFloat()
            drawLine(
                color = outline,
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 6.dp.toPx())),
            )
        }

        val sx = scrubX
        if (sx != null) {
            val index = indexFor(sx, size.width)
            val x = index * size.width / (count - 1)
            val y = pad + ((size.height - pad * 2) * (1 - (values[index] - min) / range)).toFloat()
            drawLine(outline, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.5.dp.toPx())
            drawCircle(markerRing, radius = 9.dp.toPx(), center = Offset(x, y))
            drawCircle(color, radius = 6.dp.toPx(), center = Offset(x, y))
        } else {
            val last = values.last()
            val y = pad + ((size.height - pad * 2) * (1 - (last - min) / range)).toFloat()
            if (reveal.value >= 1f) {
                drawCircle(color.copy(alpha = 0.25f), radius = 10.dp.toPx(), center = Offset(size.width, y))
                drawCircle(color, radius = 5.dp.toPx(), center = Offset(size.width, y))
            }
        }
    }
}
