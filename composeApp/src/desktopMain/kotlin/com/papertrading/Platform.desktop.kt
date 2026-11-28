package com.papertrading

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable

actual val platformSupportsDynamicColor: Boolean = false

@Composable
actual fun platformDynamicColorScheme(dark: Boolean): ColorScheme? = null

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) = Unit
