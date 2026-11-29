package com.papertrading.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.LocalTextStyle
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonColors
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Material 3 Expressive *connected button group* for single selection. Buttons morph their
 * corners when selected / pressed.
 */
@Composable
fun <T> ConnectedToggleGroup(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    showCheck: Boolean = true,
    colors: ToggleButtonColors = ToggleButtonDefaults.toggleButtonColors(),
    /** Lay the options out one per row at large text sizes, for labels too long to sit side by side. */
    stackWhenLargeText: Boolean = false,
) {
    val stacked = stackWhenLargeText && isLargeText()
    val arrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)
    val buttons: @Composable (Modifier) -> Unit = { itemModifier ->
        options.forEachIndexed { index, option ->
            val checked = option == selected
            ToggleButton(
                checked = checked,
                onCheckedChange = { onSelect(option) },
                modifier = itemModifier.semantics { role = Role.RadioButton },
                colors = colors,
                shapes = when {
                    stacked -> ToggleButtonDefaults.shapes()
                    index == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    index == options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
            ) {
                AnimatedVisibility(visible = showCheck && checked && !isLargeText(), enter = expandHorizontally(), exit = shrinkHorizontally()) {
                    Row {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                    }
                }
                // Labels may wrap to two lines at large text sizes ("My / league") rather than truncate.
                Text(
                    label(option),
                    maxLines = if (isLargeText()) 2 else 1,
                    textAlign = TextAlign.Center,
                    overflow = TextOverflow.Ellipsis,
                    autoSize = fitting(LocalTextStyle.current, minScale = 0.55f),
                )
            }
        }
    }
    if (stacked) {
        Column(modifier, verticalArrangement = arrangement) { buttons(Modifier.fillMaxWidth()) }
    } else {
        Row(modifier, horizontalArrangement = arrangement) { buttons(Modifier.weight(1f)) }
    }
}
