package com.papertrading.ui.debug

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.papertrading.domain.Account
import com.papertrading.domain.LeagueCalendar
import com.papertrading.domain.LeagueResult
import com.papertrading.domain.Tier
import com.papertrading.domain.WeekOutcome
import com.papertrading.ui.components.SectionCard
import com.papertrading.util.nowMillis

/**
 * Developer tools, available only in debug builds (the platform host passes [PlatformDebug] to
 * `App`). They never change game state, except "Replay last result", which only un-dismisses it.
 */
class PlatformDebug(
    /** Posts a sample weekly-result notification; null where the platform can't. */
    val sendTestNotification: ((LeagueResult) -> Unit)? = null,
)

/** What the debug menu can trigger; provided by the app shell. */
class DebugActions(
    val previewResult: (LeagueResult) -> Unit,
    val replayLastResult: (() -> Unit)?,
    val sendTestNotification: ((LeagueResult) -> Unit)?,
)

val LocalDebugActions = staticCompositionLocalOf<DebugActions?> { null }

/** The kinds of weekly result the debug menu can preview. */
enum class SampleResult(val label: String) { PROMOTED("Promoted"), HELD("Held"), DEMOTED("Demoted"), MISSED("Missed") }

/** A realistic sample result around the player's current league. */
fun sampleResult(kind: SampleResult, account: Account): LeagueResult {
    val week = LeagueCalendar.weekOf(nowMillis()) - 1
    val league = account.league
    return when (kind) {
        // Promote into the current league when possible, so the badge morphs into the league you're in.
        SampleResult.PROMOTED -> LeagueResult(week, league.previous ?: league, 2, 30, 640, WeekOutcome.PROMOTED, 0.063)
            .let { if (league.previous == null) it.copy(league = Tier.BRONZE) else it }
        SampleResult.HELD -> LeagueResult(week, league, 14, 30, 410, WeekOutcome.STAYED, 0.008)
        SampleResult.DEMOTED -> LeagueResult(week, league.next ?: league, 28, 30, 120, WeekOutcome.DEMOTED, -0.041)
            .let { if (league.next == null) it.copy(league = Tier.LEGEND) else it }
        SampleResult.MISSED -> LeagueResult(week, league, 30, 30, 0, WeekOutcome.STAYED, 0.0)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DebugMenuCard(actions: DebugActions, account: Account) {
    SectionCard(color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Text("Debug", style = MaterialTheme.typography.titleMedium)
        Text(
            "Debug builds only. Previews don't change your league or history.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        Text("Weekly result screen", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SampleResult.entries.forEach { kind ->
                FilledTonalButton(onClick = { actions.previewResult(sampleResult(kind, account)) }) { Text(kind.label) }
            }
        }
        actions.replayLastResult?.let { replay ->
            OutlinedButton(onClick = replay) { Text("Replay my last real result") }
        }
        actions.sendTestNotification?.let { send ->
            Spacer(Modifier.height(8.dp))
            Text("Friday notification", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SampleResult.entries.forEach { kind ->
                    OutlinedButton(onClick = { send(sampleResult(kind, account)) }) { Text(kind.label) }
                }
            }
        }
    }
}
