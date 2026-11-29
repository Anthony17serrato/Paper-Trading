package com.papertrading.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Height of the fade above pinned actions. */
private val FadeHeight = 48.dp

/**
 * Bottom-pinned actions on a gradient fade instead of a hard edge, so content visibly continues
 * underneath. The fade is transparent at the top and solid [color] (the screen's background) behind
 * the actions. Use it for every bottom-anchored action area: [PinnedActionsLayout] for a scrolling
 * screen, or directly as a `Scaffold` bottom bar.
 */
@Composable
fun FadingActions(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surface,
    content: @Composable () -> Unit,
) {
    Box(
        modifier
            .fillMaxWidth()
            .drawBehind {
                val fade = FadeHeight.toPx()
                drawRect(Brush.verticalGradient(listOf(color.copy(alpha = 0f), color), startY = 0f, endY = fade))
            }
            .padding(top = FadeHeight),
        contentAlignment = Alignment.TopCenter,
    ) { content() }
}

/**
 * A scrolling screen with [actions] pinned to the bottom over a [FadingActions] fade. [content]
 * receives the bottom padding to leave (the measured height of the actions and their fade, which
 * grows with the font size), so the end of the content can scroll clear of the actions.
 */
@Composable
fun PinnedActionsLayout(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surface,
    actions: @Composable () -> Unit,
    content: @Composable (bottomPadding: Dp) -> Unit,
) {
    val density = LocalDensity.current
    var actionsHeight by remember { mutableStateOf(FadeHeight) }
    Box(modifier) {
        content(actionsHeight)
        FadingActions(
            Modifier
                .align(Alignment.BottomCenter)
                .onSizeChanged { actionsHeight = with(density) { it.height.toDp() } },
            color = color,
            content = actions,
        )
    }
}
