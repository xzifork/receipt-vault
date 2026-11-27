package com.receiptvault.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Fixed brand colors (no Android 12 dynamic color) so screenshots are stable and the app looks the same on every device.
// Every Material 3 color role is defined explicitly so nothing falls back to Material's default purple palette.
// Palette: green primary, muted green-grey secondary, blue-grey tertiary, cool green-tinted neutrals.
private val LightColors = lightColorScheme(
    primary = Color(0xFF1F6E5C),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFA8F2DB),
    onPrimaryContainer = Color(0xFF002019),
    inversePrimary = Color(0xFF8CD5BF),
    secondary = Color(0xFF4B635B),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCDE8DD),
    onSecondaryContainer = Color(0xFF07201A),
    tertiary = Color(0xFF416277),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFC5E7FF),
    onTertiaryContainer = Color(0xFF001E2D),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF7F9FC),
    onBackground = Color(0xFF191C1B),
    surface = Color(0xFFF7F9FC),
    onSurface = Color(0xFF191C1B),
    surfaceVariant = Color(0xFFDBE5E0),
    onSurfaceVariant = Color(0xFF3F4945),
    surfaceTint = Color(0xFF1F6E5C),
    inverseSurface = Color(0xFF2D3130),
    inverseOnSurface = Color(0xFFEEF1EF),
    outline = Color(0xFF6F7975),
    outlineVariant = Color(0xFFBFC9C4),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFF7F9FC),
    surfaceDim = Color(0xFFD7DBD9),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF1F4F3),
    surfaceContainer = Color(0xFFEBEEED),
    surfaceContainerHigh = Color(0xFFE5E9E7),
    surfaceContainerHighest = Color(0xFFDFE3E1),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8CD5BF),
    onPrimary = Color(0xFF00382D),
    primaryContainer = Color(0xFF005144),
    onPrimaryContainer = Color(0xFFA8F2DB),
    inversePrimary = Color(0xFF1F6E5C),
    secondary = Color(0xFFB2CCC2),
    onSecondary = Color(0xFF1D352E),
    secondaryContainer = Color(0xFF344C44),
    onSecondaryContainer = Color(0xFFCDE8DD),
    tertiary = Color(0xFFA9CBE3),
    onTertiary = Color(0xFF0F3447),
    tertiaryContainer = Color(0xFF294A5E),
    onTertiaryContainer = Color(0xFFC5E7FF),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0F1416),
    onBackground = Color(0xFFE0E3E1),
    surface = Color(0xFF0F1416),
    onSurface = Color(0xFFE0E3E1),
    surfaceVariant = Color(0xFF3F4945),
    onSurfaceVariant = Color(0xFFBFC9C4),
    surfaceTint = Color(0xFF8CD5BF),
    inverseSurface = Color(0xFFE0E3E1),
    inverseOnSurface = Color(0xFF2D3130),
    outline = Color(0xFF89938E),
    outlineVariant = Color(0xFF3F4945),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF353A3C),
    surfaceDim = Color(0xFF0F1416),
    surfaceContainerLowest = Color(0xFF0A0F10),
    surfaceContainerLow = Color(0xFF171C1E),
    surfaceContainer = Color(0xFF1B2022),
    surfaceContainerHigh = Color(0xFF252B2C),
    surfaceContainerHighest = Color(0xFF303537),
)

/** App theme; follows the system dark mode by default. */
@Composable
fun ReceiptVaultTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
