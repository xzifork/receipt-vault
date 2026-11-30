package com.receiptvault.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix

private val LocalReceiptVaultColors = staticCompositionLocalOf { LightReceiptVaultColors }
private val LocalReceiptVaultType = staticCompositionLocalOf { DefaultReceiptVaultType }

private val LightColorScheme = LightReceiptVaultColors.toColorScheme(dark = false, inverseAccent = DarkReceiptVaultColors.accent)
private val DarkColorScheme = DarkReceiptVaultColors.toColorScheme(dark = true, inverseAccent = LightReceiptVaultColors.accent)
private val Typography = DefaultReceiptVaultType.toTypography()

/**
 * App theme ("Within Reach", docs/plans/step-4b-ui-polish.md, section 2.6): fixed colours (no dynamic colour), the
 * phone's own font, light and dark following the system by default. Provides [ReceiptVaultTheme.colors] and
 * [ReceiptVaultTheme.type], and the same tokens mapped onto Material 3's colour scheme, typography and shapes.
 */
@Composable
fun ReceiptVaultTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colors = if (darkTheme) DarkReceiptVaultColors else LightReceiptVaultColors
    CompositionLocalProvider(
        LocalReceiptVaultColors provides colors,
        LocalReceiptVaultType provides DefaultReceiptVaultType,
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
            typography = Typography,
            shapes = ReceiptVaultMaterialShapes,
            content = content,
        )
    }
}

/** The current theme's tokens. */
object ReceiptVaultTheme {
    val colors: ReceiptVaultColors
        @Composable @ReadOnlyComposable get() = LocalReceiptVaultColors.current

    val type: ReceiptVaultType
        @Composable @ReadOnlyComposable get() = LocalReceiptVaultType.current

    /**
     * The colour filter for receipt images: none in light mode, about 90 % brightness in dark mode, so no large
     * block of pure white glares on a dark screen.
     */
    val imageColorFilter: ColorFilter?
        @Composable @ReadOnlyComposable get() = imageColorFilter(colors.imageDim)
}

/** A brightness filter for [dim] (1 = unchanged), or null when nothing changes. */
internal fun imageColorFilter(dim: Float): ColorFilter? =
    if (dim >= 1f) null else ColorFilter.colorMatrix(ColorMatrix().apply { setToScale(dim, dim, dim, 1f) })
