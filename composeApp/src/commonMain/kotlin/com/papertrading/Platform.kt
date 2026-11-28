package com.papertrading

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable

/** Whether the platform can derive a colour scheme from the user's wallpaper (Android 12+). */
expect val platformSupportsDynamicColor: Boolean

/** Wallpaper-based colour scheme, or `null` where unsupported. */
@Composable
expect fun platformDynamicColorScheme(dark: Boolean): ColorScheme?

/** System back gesture / button handling. No-op on platforms without a system back affordance. */
@Composable
expect fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit)
