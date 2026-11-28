package com.papertrading.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.papertrading.data.ThemeMode
import com.papertrading.platformDynamicColorScheme

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

private val AppTypography: Typography = Typography().run {
    fun TextStyle.emphasize(weight: FontWeight, tracking: Float? = null) =
        copy(fontWeight = weight, letterSpacing = tracking?.sp ?: letterSpacing)
    copy(
        displayLarge = displayLarge.emphasize(FontWeight.Black, -1.5f),
        displayMedium = displayMedium.emphasize(FontWeight.ExtraBold, -1f),
        displaySmall = displaySmall.emphasize(FontWeight.ExtraBold, -0.5f),
        headlineLarge = headlineLarge.emphasize(FontWeight.Bold, -0.5f),
        headlineMedium = headlineMedium.emphasize(FontWeight.Bold, -0.25f),
        headlineSmall = headlineSmall.emphasize(FontWeight.Bold),
        titleLarge = titleLarge.emphasize(FontWeight.Bold),
        titleMedium = titleMedium.emphasize(FontWeight.SemiBold),
        titleSmall = titleSmall.emphasize(FontWeight.SemiBold),
        labelLarge = labelLarge.emphasize(FontWeight.SemiBold),
    )
}

private val LocalIsDarkTheme = staticCompositionLocalOf { false }

object AppTheme {
    val marketColors: MarketColors
        @Composable @ReadOnlyComposable get() = LocalMarketColors.current

    val isDark: Boolean
        @Composable @ReadOnlyComposable get() = LocalIsDarkTheme.current
}

@Composable
fun PaperTradingTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colorScheme = (if (dynamicColor) platformDynamicColorScheme(dark) else null)
        ?: if (dark) DarkColors else LightColors

    CompositionLocalProvider(
        LocalMarketColors provides if (dark) DarkMarketColors else LightMarketColors,
        LocalIsDarkTheme provides dark,
    ) {
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            motionScheme = MotionScheme.expressive(),
            shapes = AppShapes,
            typography = AppTypography,
            content = content,
        )
    }
}
