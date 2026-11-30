package com.receiptvault.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * The app's fixed colour tokens (docs/plans/step-4b-ui-polish.md, section 2.6): neutral greys, one teal accent for
 * "act here", red only for what cannot be undone. No dynamic colour, so screenshots are stable and the app looks the
 * same on every phone. Read them through [ReceiptVaultTheme.colors]; they are also mapped onto Material 3's
 * [ColorScheme] ([toColorScheme]) so that no Material component falls back to Material's default palette.
 */
@Immutable
data class ReceiptVaultColors(
    /** Screen background. */
    val bg: Color,
    /** Capture bar, info strip, sheets, dialogs, cards. */
    val surface: Color,
    /** Tonal buttons and choice tiles ("surface2" in the design). */
    val tray: Color,
    /** Text, notes and reversible actions. */
    val ink: Color,
    /** Secondary text ("ink2" in the design). */
    val fadedInk: Color,
    /** Dividers and outlines. */
    val hairline: Color,
    /** Scan, Restore, Save, progress and the New mark. */
    val accent: Color,
    val onAccent: Color,
    /** Marked rows and icon tiles; text on it is [ink]. */
    val accentWash: Color,
    /** Irreversible actions and 3 days or fewer left. */
    val red: Color,
    val onRed: Color,
    /** Trash banner and error tiles; text on it is [ink]. */
    val redWash: Color,
    /** The viewer's background behind a page. */
    val desk: Color,
    /** Behind a receipt image. */
    val paper: Color,
    /** A neighbouring page's edge peeking in at the viewer's side. */
    val peek: Color,
    /** The peek's 1 dp outline, so it stands out from the light desk (transparent in dark mode). */
    val peekLine: Color,
    /** The "n / N" page pill over the desk: the same dark glass in light and dark mode, as in the design. */
    val pill: Color,
    val pillText: Color,
    /** Behind dialogs and sheets. */
    val scrim: Color,
    val snackbar: Color,
    val snackbarText: Color,
    /** The snackbar's 1 dp outline (transparent in light mode). */
    val snackbarLine: Color,
    /** Disabled text (exempt from contrast rules). */
    val disabled: Color,
    /** Brightness of receipt images: 1 in light mode, slightly dimmed in dark mode. */
    val imageDim: Float,
)

internal val LightReceiptVaultColors = ReceiptVaultColors(
    bg = Color(0xFFF2F3F3),
    surface = Color(0xFFFFFFFF),
    tray = Color(0xFFE6E7E8),
    ink = Color(0xFF1E1F21),
    fadedInk = Color(0xFF5C5F64),
    hairline = Color(0xFFD5D7DA),
    accent = Color(0xFF0B6B70),
    onAccent = Color(0xFFFFFFFF),
    accentWash = Color(0xFFD3ECEC),
    red = Color(0xFFB3261E),
    onRed = Color(0xFFFFFFFF),
    redWash = Color(0xFFF7DEDB),
    desk = Color(0xFFD9DADC),
    paper = Color(0xFFFFFFFF),
    peek = Color(0xFFFFFFFF),
    peekLine = Color(0xFFB4B7BB),
    pill = Color(red = 30, green = 31, blue = 33, alpha = 209),
    pillText = Color(0xFFFFFFFF),
    scrim = Color(red = 20, green = 21, blue = 24, alpha = 128),
    snackbar = Color(0xFF1E1F21),
    snackbarText = Color(0xFFF2F3F3),
    snackbarLine = Color.Transparent,
    disabled = Color(0xFF9EA0A5),
    imageDim = 1f,
)

internal val DarkReceiptVaultColors = ReceiptVaultColors(
    bg = Color(0xFF1B1C1E),
    surface = Color(0xFF242528),
    tray = Color(0xFF303135),
    ink = Color(0xFFE8E8EA),
    fadedInk = Color(0xFFA9ABB0),
    hairline = Color(0xFF3A3B40),
    accent = Color(0xFF7CD2CF),
    onAccent = Color(0xFF00363A),
    accentWash = Color(0xFF1E4446),
    red = Color(0xFFFF8A80),
    onRed = Color(0xFF3B0907),
    redWash = Color(0xFF4A2422),
    desk = Color(0xFF2E2F33),
    paper = Color(0xFFFFFFFF),
    peek = Color(0xFFFFFFFF).copy(alpha = 0.45f),
    peekLine = Color.Transparent,
    pill = Color(red = 30, green = 31, blue = 33, alpha = 209),
    pillText = Color(0xFFFFFFFF),
    scrim = Color(red = 0, green = 0, blue = 0, alpha = 153),
    snackbar = Color(0xFF303135),
    snackbarText = Color(0xFFE8E8EA),
    snackbarLine = Color(0xFF4A4B50),
    disabled = Color(0xFF62646A),
    imageDim = 0.9f,
)

/**
 * Every Material 3 role mapped onto the tokens (section 2.6's table). Secondary and tertiary roles are neutral; the
 * surface tint is the surface itself, so elevation never tints anything teal. Every role is set, so the base scheme
 * this copies from contributes nothing.
 */
internal fun ReceiptVaultColors.toColorScheme(dark: Boolean, inverseAccent: Color): ColorScheme =
    (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = accentWash,
        onPrimaryContainer = ink,
        inversePrimary = inverseAccent,
        secondary = fadedInk,
        onSecondary = surface,
        secondaryContainer = tray,
        onSecondaryContainer = ink,
        tertiary = fadedInk,
        onTertiary = surface,
        tertiaryContainer = tray,
        onTertiaryContainer = ink,
        background = bg,
        onBackground = ink,
        surface = surface,
        onSurface = ink,
        surfaceVariant = tray,
        onSurfaceVariant = fadedInk,
        surfaceTint = surface,
        inverseSurface = snackbar,
        inverseOnSurface = snackbarText,
        error = red,
        onError = onRed,
        errorContainer = redWash,
        onErrorContainer = ink,
        outline = fadedInk,
        outlineVariant = hairline,
        scrim = scrim,
        surfaceBright = surface,
        surfaceDim = bg,
        surfaceContainer = surface,
        surfaceContainerHigh = tray,
        surfaceContainerHighest = tray,
        surfaceContainerLow = surface,
        surfaceContainerLowest = surface,
        primaryFixed = accentWash,
        primaryFixedDim = accentWash,
        onPrimaryFixed = ink,
        onPrimaryFixedVariant = fadedInk,
        secondaryFixed = tray,
        secondaryFixedDim = tray,
        onSecondaryFixed = ink,
        onSecondaryFixedVariant = fadedInk,
        tertiaryFixed = tray,
        tertiaryFixedDim = tray,
        onTertiaryFixed = ink,
        onTertiaryFixedVariant = fadedInk,
    )
