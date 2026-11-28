package com.papertrading.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.papertrading.domain.Tier

// Brand scheme generated around an emerald seed with a violet tertiary accent.
val LightColors = lightColorScheme(
    primary = Color(0xFF006C4C),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF89F8C7),
    onPrimaryContainer = Color(0xFF002114),
    secondary = Color(0xFF4D6357),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCFE9D9),
    onSecondaryContainer = Color(0xFF092016),
    tertiary = Color(0xFF6B4FA0),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFEDDCFF),
    onTertiaryContainer = Color(0xFF250059),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF5FBF5),
    onBackground = Color(0xFF171D1A),
    surface = Color(0xFFF5FBF5),
    onSurface = Color(0xFF171D1A),
    surfaceVariant = Color(0xFFDBE5DD),
    onSurfaceVariant = Color(0xFF404943),
    outline = Color(0xFF707973),
    outlineVariant = Color(0xFFBFC9C2),
    inverseSurface = Color(0xFF2C322E),
    inverseOnSurface = Color(0xFFECF2ED),
    inversePrimary = Color(0xFF6CDBAC),
    surfaceTint = Color(0xFF006C4C),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFF5FBF5),
    surfaceDim = Color(0xFFD5DBD6),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFEFF5EF),
    surfaceContainer = Color(0xFFE9EFEA),
    surfaceContainerHigh = Color(0xFFE4EAE4),
    surfaceContainerHighest = Color(0xFFDEE4DE),
)

val DarkColors = darkColorScheme(
    primary = Color(0xFF6CDBAC),
    onPrimary = Color(0xFF003826),
    primaryContainer = Color(0xFF005138),
    onPrimaryContainer = Color(0xFF89F8C7),
    secondary = Color(0xFFB3CCBE),
    onSecondary = Color(0xFF1F352A),
    secondaryContainer = Color(0xFF354B40),
    onSecondaryContainer = Color(0xFFCFE9D9),
    tertiary = Color(0xFFD6BAFF),
    onTertiary = Color(0xFF3C2470),
    tertiaryContainer = Color(0xFF533A87),
    onTertiaryContainer = Color(0xFFEDDCFF),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0F1512),
    onBackground = Color(0xFFDEE4DE),
    surface = Color(0xFF0F1512),
    onSurface = Color(0xFFDEE4DE),
    surfaceVariant = Color(0xFF404943),
    onSurfaceVariant = Color(0xFFBFC9C2),
    outline = Color(0xFF89938C),
    outlineVariant = Color(0xFF404943),
    inverseSurface = Color(0xFFDEE4DE),
    inverseOnSurface = Color(0xFF2C322E),
    inversePrimary = Color(0xFF006C4C),
    surfaceTint = Color(0xFF6CDBAC),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF353B37),
    surfaceDim = Color(0xFF0F1512),
    surfaceContainerLowest = Color(0xFF0A0F0D),
    surfaceContainerLow = Color(0xFF171D1A),
    surfaceContainer = Color(0xFF1B211E),
    surfaceContainerHigh = Color(0xFF252B28),
    surfaceContainerHighest = Color(0xFF303633),
)

/** Semantic colours for market moves that stay readable on both brand and dynamic schemes. */
@Immutable
data class MarketColors(
    val gain: Color,
    val onGain: Color,
    val gainContainer: Color,
    val onGainContainer: Color,
    val loss: Color,
    val onLoss: Color,
    val lossContainer: Color,
    val onLossContainer: Color,
    val risk: Color,
    val riskContainer: Color,
) {
    fun forChange(value: Double): Color = if (value < 0) loss else gain
    fun containerForChange(value: Double): Color = if (value < 0) lossContainer else gainContainer
    fun onContainerForChange(value: Double): Color = if (value < 0) onLossContainer else onGainContainer
}

val LightMarketColors = MarketColors(
    gain = Color(0xFF0B8A4F),
    onGain = Color(0xFFFFFFFF),
    gainContainer = Color(0xFFB8F5D2),
    onGainContainer = Color(0xFF00391F),
    loss = Color(0xFFC62F3A),
    onLoss = Color(0xFFFFFFFF),
    lossContainer = Color(0xFFFFDAD8),
    onLossContainer = Color(0xFF5C0010),
    risk = Color(0xFFB25E00),
    riskContainer = Color(0xFFFFDCBE),
)

val DarkMarketColors = MarketColors(
    gain = Color(0xFF5BE3A0),
    onGain = Color(0xFF003920),
    gainContainer = Color(0xFF00522F),
    onGainContainer = Color(0xFFB8F5D2),
    loss = Color(0xFFFF8A86),
    onLoss = Color(0xFF680013),
    lossContainer = Color(0xFF8C1826),
    onLossContainer = Color(0xFFFFDAD8),
    risk = Color(0xFFFFB872),
    riskContainer = Color(0xFF6A3800),
)

val LocalMarketColors = staticCompositionLocalOf { LightMarketColors }

fun Tier.color(dark: Boolean): Color = when (this) {
    Tier.BRONZE -> if (dark) Color(0xFFE7A27A) else Color(0xFF9A4F23)
    Tier.SILVER -> if (dark) Color(0xFFC9D1D9) else Color(0xFF5E6873)
    Tier.GOLD -> if (dark) Color(0xFFFFD45C) else Color(0xFF8E6A00)
    Tier.PLATINUM -> if (dark) Color(0xFF7FE0E0) else Color(0xFF00696B)
    Tier.DIAMOND -> if (dark) Color(0xFFA9C7FF) else Color(0xFF2D5DB8)
    Tier.LEGEND -> if (dark) Color(0xFFF0B3FF) else Color(0xFF8A2BA8)
}

fun Tier.containerColor(dark: Boolean): Color = when (this) {
    Tier.BRONZE -> if (dark) Color(0xFF5A2E12) else Color(0xFFFFDBC9)
    Tier.SILVER -> if (dark) Color(0xFF3A434C) else Color(0xFFE1E7EE)
    Tier.GOLD -> if (dark) Color(0xFF5A4300) else Color(0xFFFFE08A)
    Tier.PLATINUM -> if (dark) Color(0xFF004F51) else Color(0xFFB4F1F0)
    Tier.DIAMOND -> if (dark) Color(0xFF1A3D7C) else Color(0xFFD8E2FF)
    Tier.LEGEND -> if (dark) Color(0xFF6A1186) else Color(0xFFFBD7FF)
}
