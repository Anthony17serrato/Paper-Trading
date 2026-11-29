package com.papertrading.ui.onboarding

import com.papertrading.data.HandleRegistry
import com.papertrading.data.remote.HandleClaim
import com.papertrading.domain.Handles
import kotlinx.coroutines.delay
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import com.papertrading.LocalAnalytics
import com.papertrading.AnalyticsEvent
import com.papertrading.ui.components.LocalOnline
import com.papertrading.PlatformBackHandler
import com.papertrading.NotificationAccess
import com.papertrading.LocalPlatformNotifications
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.ui.unit.em
import com.papertrading.ui.components.fitting
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.papertrading.domain.Avatar
import com.papertrading.domain.RiskAppetite
import com.papertrading.ui.components.AppShapes
import com.papertrading.ui.components.ConnectedToggleGroup
import com.papertrading.ui.components.MorphingBlob
import com.papertrading.ui.components.avatarColor
import com.papertrading.ui.components.rememberPolygonShape
import com.papertrading.domain.Progression
import com.papertrading.util.formatMoney

private val Emojis = listOf("🦊", "🐺", "🦁", "🐯", "🦉", "🐬", "🐙", "🦄", "🐉", "🦅", "🐼", "🐢", "🚀", "⚡", "🎯", "🌵", "🍀", "💎")
private val Hues = listOf(150f, 200f, 260f, 300f, 340f, 20f, 45f, 90f)

fun interface CreateProfile {
    fun create(displayName: String, handle: String, avatar: Avatar, bio: String, riskAppetite: RiskAppetite)
}

@Composable
fun OnboardingScreen(handles: HandleRegistry, onCreate: CreateProfile) {
    var name by rememberSaveable { mutableStateOf("") }
    var handle by rememberSaveable { mutableStateOf("") }
    var handleEdited by rememberSaveable { mutableStateOf(false) }
    // Handles known to be in use (real players' and AI), filled in as the player types.
    var taken by remember { mutableStateOf(emptySet<String>()) }
    var checkedStems by remember { mutableStateOf(emptySet<String>()) }
    var claiming by remember { mutableStateOf(false) }
    var claimError by remember { mutableStateOf<String?>(null) }
    var bio by rememberSaveable { mutableStateOf("") }
    var emojiIndex by rememberSaveable { mutableIntStateOf(0) }
    var shapeIndex by rememberSaveable { mutableIntStateOf(0) }
    var hue by rememberSaveable { mutableFloatStateOf(Hues.first()) }
    var appetite by rememberSaveable { mutableStateOf(RiskAppetite.BALANCED) }

    val avatar = Avatar(Emojis[emojiIndex], shapeIndex, hue)
    // Until the player types their own, the handle follows the name: the closest one that's free.
    val effectiveHandle = if (handleEdited) handle else Handles.nextAvailable(Handles.fromName(name), taken)
    val stem = Handles.stem(if (handleEdited) handle else Handles.fromName(name))
    val checked = stem.isEmpty() || stem in checkedStems
    LaunchedEffect(stem) {
        if (stem.isEmpty() || stem in checkedStems) return@LaunchedEffect
        delay(250) // Wait for typing to pause.
        handles.takenStartingWith(stem)?.let { found ->
            taken = taken + found
            checkedStems = checkedStems + stem
        }
    }
    LaunchedEffect(effectiveHandle) { claimError = null }
    val nameError = name.isNotBlank() && name.trim().length !in 2..24
    val handleError = when {
        effectiveHandle.isEmpty() -> null
        !Handles.isValid(effectiveHandle) -> "3–20 lowercase letters, numbers or _"
        effectiveHandle in taken -> "@$effectiveHandle is taken. Try @${Handles.nextAvailable(effectiveHandle, taken)}"
        else -> claimError
    }
    val canSubmit = name.trim().length in 2..24 && effectiveHandle.isNotEmpty() && handleError == null && !claiming

    // After the form, explain the Friday notification before the system prompt (only if it can still be asked).
    val notifications = LocalPlatformNotifications.current
    val scope = rememberCoroutineScope()
    var explainNotifications by rememberSaveable { mutableStateOf(false) }
    val analytics = LocalAnalytics.current
    LaunchedEffect(Unit) { analytics.log(AnalyticsEvent.ONBOARDING_STARTED) }
    val create = {
        analytics.log(AnalyticsEvent.PROFILE_CREATED, mapOf("risk_appetite" to appetite.name.lowercase()))
        onCreate.create(name, effectiveHandle, avatar, bio, appetite)
    }
    val submit: () -> Unit = {
        if (canSubmit) {
            scope.launch {
                // Reserve the handle first: if someone took it meanwhile, the field moves to the next free one.
                claiming = true
                val claim = handles.claim(effectiveHandle)
                claiming = false
                when (claim) {
                    HandleClaim.Claimed -> when {
                        notifications == null -> create()
                        notifications.access() == NotificationAccess.NOT_ASKED -> explainNotifications = true
                        else -> create()
                    }
                    HandleClaim.Taken -> taken = taken + effectiveHandle
                    is HandleClaim.Failed -> claimError = claim.message
                }
            }
        }
    }
    PlatformBackHandler(enabled = explainNotifications) { explainNotifications = false }

    val motion = MaterialTheme.motionScheme
    AnimatedContent(
        targetState = explainNotifications,
        transitionSpec = {
            (fadeIn(motion.defaultEffectsSpec()) + slideInHorizontally(motion.defaultSpatialSpec()) { if (targetState) it / 4 else -it / 4 }) togetherWith
                fadeOut(motion.fastEffectsSpec())
        },
        label = "onboarding-step",
    ) { explaining ->
        if (explaining) {
            NotificationsStep(
                onEnable = {
                    scope.launch {
                        val allowed = notifications?.request() == true
                        analytics.log(AnalyticsEvent.NOTIFICATIONS_CHOICE, mapOf("choice" to if (allowed) "allowed" else "denied"))
                        create()
                    }
                },
                onSkip = {
                    analytics.log(AnalyticsEvent.NOTIFICATIONS_CHOICE, mapOf("choice" to "skipped"))
                    create()
                },
            )
        } else {
            BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                val wide = maxWidth >= 840.dp
                val form: @Composable (Modifier) -> Unit = { modifier ->
                    Column(
                        modifier.verticalScroll(rememberScrollState()).imePadding().padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        if (!wide) Hero(avatar, Modifier.fillMaxWidth().heightIn(min = 300.dp))

                        Text("Create your trader profile", style = MaterialTheme.typography.headlineMedium)

                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it.take(24) },
                            label = { Text("Display name") },
                            singleLine = true,
                            isError = nameError,
                            supportingText = if (nameError) ({ Text("2–24 characters") }) else null,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                            shape = MaterialTheme.shapes.large,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = effectiveHandle,
                            onValueChange = {
                                handleEdited = true
                                handle = Handles.clean(it)
                            },
                            label = { Text("Handle") },
                            prefix = { Text("@") },
                            singleLine = true,
                            isError = handleError != null,
                            supportingText = when {
                                handleError != null -> ({ Text(handleError) })
                                effectiveHandle.isNotEmpty() && checked -> ({ Text("@$effectiveHandle is available") })
                                else -> null
                            },
                            shape = MaterialTheme.shapes.large,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = bio,
                            onValueChange = { bio = it.take(80) },
                            label = { Text("Trading motto (optional)") },
                            singleLine = true,
                            shape = MaterialTheme.shapes.large,
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Label("Avatar")
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                            itemsIndexed(Emojis) { index, emoji ->
                                val selected = index == emojiIndex
                                Box(
                                    Modifier
                                        .size(52.dp)
                                        .clip(CircleShape)
                                        .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
                                        .clickable { emojiIndex = index },
                                    contentAlignment = Alignment.Center,
                                ) { Text(emoji, fontSize = 24.sp) }
                            }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                            itemsIndexed(AppShapes.avatarShapes) { index, polygon ->
                                val selected = index == shapeIndex
                                val shape = rememberPolygonShape(polygon)
                                Box(
                                    Modifier
                                        .size(48.dp)
                                        .clip(shape)
                                        .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest)
                                        .clickable { shapeIndex = index },
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Hues.forEach { h ->
                                val selected = h == hue
                                Box(
                                    Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(avatarColor(h))
                                        .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier)
                                        .clickable { hue = h },
                                )
                            }
                        }

                        Label("Risk appetite")
                        ConnectedToggleGroup(
                            options = RiskAppetite.entries,
                            selected = appetite,
                            onSelect = { appetite = it },
                            label = { it.label },
                            modifier = Modifier.fillMaxWidth(),
                            showCheck = false,
                            // "Conservative" / "Aggressive" can't sit three across at large text sizes.
                            stackWhenLargeText = true,
                        )

                        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    "Everyone starts with ${Progression.STARTING_BALANCE.formatMoney(0)}",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    "Every US stock is yours to trade. Rank up with good, well-sized trades to unlock more " +
                                        "buying power and bigger positions. Don't like where a run is heading? Start a new one anytime.",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }

                        Button(
                            onClick = submit,
                            // Joining publishes a profile, so it needs a connection.
                            enabled = canSubmit && LocalOnline.current,
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                        ) {
                            Text("Join the league", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.size(8.dp))
                            Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.size(22.dp))
                        }
                    }
                }

                if (wide) {
                    Row(Modifier.fillMaxSize()) {
                        Hero(avatar, Modifier.weight(1f).fillMaxHeight().padding(24.dp))
                        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                            form(Modifier.widthIn(max = 560.dp))
                        }
                    }
                } else {
                    form(Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun Hero(avatar: Avatar, modifier: Modifier) {
    Surface(modifier, shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primaryContainer) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            MorphingBlob(
                start = AppShapes.avatar(avatar.shape),
                end = MaterialShapes.SoftBurst,
                color = avatarColor(avatar.hue),
                modifier = Modifier.size(150.dp),
            ) {
                Text(avatar.emoji, fontSize = 64.sp)
            }
            Spacer(Modifier.height(20.dp))
            Text(
                "Paper Trading League",
                // em line height tightens with the text when it auto-sizes down on small, large-text screens.
                style = MaterialTheme.typography.headlineLarge.copy(lineHeight = 1.2.em),
                maxLines = 3,
                autoSize = fitting(MaterialTheme.typography.headlineLarge, minScale = 0.6f),
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Trade real US stocks with paper money, risk-free. Climb the leagues with a risk-adjusted score.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
}
