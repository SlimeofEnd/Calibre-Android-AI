package com.calibre.android.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val CalibreBrown = Color(0xFF5C2C06)
val CalibreBrownContainer = Color(0xFFF3E2D0)
val CalibreGold = Color(0xFFC68B1B)
val CalibreSlate = Color(0xFF4E6B73)
val CalibreSlateContainer = Color(0xFFD6E5E9)
val CalibreParchment = Color(0xFFFAF6EE)
val CalibreCardLight = Color(0xFFFFFFFF)
val CalibreInk = Color(0xFF1F1B16)

val CalibreDarkBg = Color(0xFF161310)
val CalibreDarkSurface = Color(0xFF211C18)
val CalibreGoldLight = Color(0xFFF0BE5E)

private val LightColors = lightColorScheme(
    primary = CalibreBrown,
    onPrimary = Color.White,
    primaryContainer = CalibreBrownContainer,
    onPrimaryContainer = Color(0xFF331702),
    secondary = CalibreSlate,
    onSecondary = Color.White,
    secondaryContainer = CalibreSlateContainer,
    onSecondaryContainer = Color(0xFF192B30),
    tertiary = CalibreGold,
    onTertiary = Color.White,
    background = CalibreParchment,
    onBackground = CalibreInk,
    surface = CalibreCardLight,
    onSurface = CalibreInk,
    surfaceVariant = Color(0xFFEDE6D8),
    onSurfaceVariant = Color(0xFF574C3F),
    outline = Color(0xFFBBAFA0)
)

private val DarkColors = darkColorScheme(
    primary = CalibreGoldLight,
    onPrimary = Color(0xFF3A1C03),
    primaryContainer = Color(0xFF4F2808),
    onPrimaryContainer = Color(0xFFF6DFB3),
    secondary = Color(0xFF9BC2CC),
    onSecondary = Color(0xFF172C32),
    secondaryContainer = Color(0xFF2D454D),
    onSecondaryContainer = Color(0xFFCDE3E9),
    tertiary = CalibreGold,
    onTertiary = Color(0xFF2E1B00),
    background = CalibreDarkBg,
    onBackground = Color(0xFFEDE4D7),
    surface = CalibreDarkSurface,
    onSurface = Color(0xFFEDE4D7),
    surfaceVariant = Color(0xFF312A24),
    onSurfaceVariant = Color(0xFFC5B9A8),
    outline = Color(0xFF6B5F50)
)

@Composable
fun CalibreAndroidTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}
