package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = GoldGlow,
    onPrimary = DeepObsidian,
    primaryContainer = SlateInk,
    onPrimaryContainer = GoldGlow,
    secondary = CobaltBrand,
    onSecondary = Color.White,
    secondaryContainer = DarkSurfaceVariant,
    onSecondaryContainer = CobaltSoft,
    tertiary = ChampagneAmber,
    onTertiary = Color.White,
    background = DarkBackground,
    onBackground = LightTextOnDark,
    surface = DarkSurface,
    onSurface = LightTextOnDark,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = MutedTextOnDark,
    outline = DarkBorder,
    error = CrimsonSale,
    onError = Color.White
)

private val LightColorScheme = lightColorScheme(
    primary = MidnightSlate,
    onPrimary = Color.White,
    primaryContainer = SoftSurfaceVariant,
    onPrimaryContainer = MidnightSlate,
    secondary = CobaltBrand,
    onSecondary = Color.White,
    secondaryContainer = CobaltSoft,
    onSecondaryContainer = MidnightSlate,
    tertiary = ChampagneAmber,
    onTertiary = Color.White,
    tertiaryContainer = WarmGoldSoft,
    onTertiaryContainer = DeepObsidian,
    background = AlabasterBg,
    onBackground = MidnightSlate,
    surface = PureCard,
    onSurface = MidnightSlate,
    surfaceVariant = SoftSurfaceVariant,
    onSurfaceVariant = MutedSlate,
    outline = SlateBorder,
    error = CrimsonSale,
    onError = Color.White
)

@Composable
fun PremiumHubTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
