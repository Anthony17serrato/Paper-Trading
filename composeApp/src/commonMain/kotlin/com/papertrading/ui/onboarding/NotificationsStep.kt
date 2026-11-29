package com.papertrading.ui.onboarding

import androidx.compose.foundation.layout.fillMaxHeight
import com.papertrading.ui.components.PinnedActionsLayout
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.papertrading.domain.LeagueResult
import com.papertrading.domain.Tier
import com.papertrading.domain.WeekOutcome
import com.papertrading.domain.WeeklyResultCopy
import com.papertrading.ui.components.MorphingBlob
import com.papertrading.ui.components.fitting
import com.papertrading.ui.components.isLargeText

/**
 * Onboarding step that explains the one notification the app sends (the Friday league result)
 * before the system permission prompt appears. Nothing is asked without this context.
 */
@Composable
fun NotificationsStep(onEnable: () -> Unit, onSkip: () -> Unit, modifier: Modifier = Modifier) {
    // The explanation scrolls under a fade; the choice stays pinned at the bottom, always in reach.
    PinnedActionsLayout(
        modifier = modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        actions = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 12.dp),
            ) {
                Button(
                    onClick = onEnable,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                ) { Text("Turn on notifications", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center) }
                TextButton(onClick = onSkip, modifier = Modifier.heightIn(min = 48.dp)) { Text("Not now") }
                Text(
                    "You can change this anytime in Profile.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        },
    ) { bottomPadding ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = bottomPadding + 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Spacer(Modifier.height(8.dp))
                MorphingBlob(
                    start = MaterialShapes.Cookie9Sided,
                    end = MaterialShapes.SoftBurst,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(if (isLargeText()) 112.dp else 168.dp),
                ) {
                    Icon(
                        Icons.Rounded.NotificationsActive,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(if (isLargeText()) 48.dp else 72.dp),
                    )
                }
                Text(
                    "Know how your week went",
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                    autoSize = fitting(MaterialTheme.typography.headlineMedium, minScale = 0.7f),
                )
                Text(
                    "Your league week ends every Friday after the US market closes. Paper League sends you one " +
                        "notification then, with your result: whether you moved up, held your ground or dropped a league.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                NotificationPreview()

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "One a week. No marketing, no other alerts.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }

            }
        }
    }
}

/** What the Friday notification looks like, so the player knows exactly what they're agreeing to. */
@Composable
private fun NotificationPreview() {
    val sample = LeagueResult(0, Tier.BRONZE, 2, 30, 640, WeekOutcome.PROMOTED, 0.063)
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.EmojiEvents, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "Paper League · Friday",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(WeeklyResultCopy.notificationTitle(sample), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(WeeklyResultCopy.summary(sample), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
