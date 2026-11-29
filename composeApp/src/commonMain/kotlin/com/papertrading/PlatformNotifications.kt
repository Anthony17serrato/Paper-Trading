package com.papertrading

import androidx.compose.runtime.staticCompositionLocalOf

/** Whether the app may post the Friday league-result notification. */
enum class NotificationAccess {
    GRANTED,

    /** The system prompt hasn't been shown yet (or may be shown again). */
    NOT_ASKED,

    /** Denied; only the system settings can turn it back on. */
    DENIED,
}

/**
 * The platform's notification permission, behind an explanation the app shows first (the
 * onboarding step and the Profile setting). The system prompt is never shown without context.
 */
interface PlatformNotifications {
    suspend fun access(): NotificationAccess

    /** Shows the system prompt (or the settings when it can't be shown) and returns whether notifications are on. */
    suspend fun request(): Boolean

    /** Opens the system notification settings for this app. */
    fun openSettings()
}

/** Null where the platform has no notifications (desktop preview). */
val LocalPlatformNotifications = staticCompositionLocalOf<PlatformNotifications?> { null }
