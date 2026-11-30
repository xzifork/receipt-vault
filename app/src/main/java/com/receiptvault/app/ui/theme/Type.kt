package com.receiptvault.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/**
 * The type scale (docs/plans/step-4b-ui-polish.md, section 2.6). No `FontFamily` is set anywhere, so the phone's own
 * font is used (a font the user chose is never overridden; owner decision). Weights are only 400, 500 and 700,
 * because system and user fonts often ship only those and 600 falls back unpredictably. Numbers use tabular figures.
 * Sizes are in sp, so they follow the phone's font size.
 */
@Immutable
data class ReceiptVaultType(
    /** Full-screen surface titles ("Backup saved and checked"), 24/30 700. */
    val surfaceTitle: TextStyle,
    /** The list's day number and the trash's days left, 22/24 700, tabular. */
    val dayStub: TextStyle,
    /** App-bar titles, 19/24 700. */
    val appBar: TextStyle,
    /** Dialog and sheet titles, 19/25 700. */
    val dialogTitle: TextStyle,
    /** A row's time and the month header, 15/20 700, tabular (the header's year is 400). */
    val rowTime: TextStyle,
    /** Button labels, 14/20 500. */
    val button: TextStyle,
    /** The capture bar's button labels, 15/20 500. */
    val captureButton: TextStyle,
    /** Body text, 14/21 400. */
    val body: TextStyle,
    /** Meta lines such as "2 pages", 12.5/18 400. */
    val meta: TextStyle,
    /** Small labels (stub weekday, "days left"), 11/14 500. */
    val smallLabel: TextStyle,
    /** The "New" tag, 11/14 700. */
    val tag: TextStyle,
) {
    /** Every style by name (ThemeTokensTest checks their weights and font families). */
    fun all(): Map<String, TextStyle> = mapOf(
        "surfaceTitle" to surfaceTitle,
        "dayStub" to dayStub,
        "appBar" to appBar,
        "dialogTitle" to dialogTitle,
        "rowTime" to rowTime,
        "button" to button,
        "captureButton" to captureButton,
        "body" to body,
        "meta" to meta,
        "smallLabel" to smallLabel,
        "tag" to tag,
    )
}

/** Tabular figures, so dates, times, counts and sizes line up. */
internal const val TABULAR_NUMBERS = "tnum"

private fun style(size: TextUnit, lineHeight: TextUnit, weight: FontWeight, tabular: Boolean = false) = TextStyle(
    fontSize = size,
    lineHeight = lineHeight,
    fontWeight = weight,
    fontFeatureSettings = if (tabular) TABULAR_NUMBERS else null,
)

internal val DefaultReceiptVaultType = ReceiptVaultType(
    surfaceTitle = style(24.sp, 30.sp, FontWeight.Bold),
    dayStub = style(22.sp, 24.sp, FontWeight.Bold, tabular = true),
    appBar = style(19.sp, 24.sp, FontWeight.Bold),
    dialogTitle = style(19.sp, 25.sp, FontWeight.Bold),
    rowTime = style(15.sp, 20.sp, FontWeight.Bold, tabular = true),
    button = style(14.sp, 20.sp, FontWeight.Medium),
    captureButton = style(15.sp, 20.sp, FontWeight.Medium),
    body = style(14.sp, 21.sp, FontWeight.Normal),
    meta = style(12.5.sp, 18.sp, FontWeight.Normal),
    smallLabel = style(11.sp, 14.sp, FontWeight.Medium),
    tag = style(11.sp, 14.sp, FontWeight.Bold),
)

/**
 * Material 3's roles mapped onto the scale (section 2.6), so Material components that pick a role themselves use the
 * app's sizes and weights and never Material's default font family. Roles the design does not use (display, large
 * headlines) take the nearest style; the emphasized roles are the same styles.
 */
internal fun ReceiptVaultType.toTypography(): Typography {
    val labelMedium = meta.copy(fontWeight = FontWeight.Medium)
    return Typography(
        displayLarge = surfaceTitle,
        displayMedium = surfaceTitle,
        displaySmall = surfaceTitle,
        headlineLarge = surfaceTitle,
        headlineMedium = surfaceTitle,
        headlineSmall = surfaceTitle,
        titleLarge = appBar,
        titleMedium = dialogTitle,
        titleSmall = rowTime,
        bodyLarge = body,
        bodyMedium = body,
        bodySmall = meta,
        labelLarge = button,
        labelMedium = labelMedium,
        labelSmall = smallLabel,
        displayLargeEmphasized = surfaceTitle,
        displayMediumEmphasized = surfaceTitle,
        displaySmallEmphasized = surfaceTitle,
        headlineLargeEmphasized = surfaceTitle,
        headlineMediumEmphasized = surfaceTitle,
        headlineSmallEmphasized = surfaceTitle,
        titleLargeEmphasized = appBar,
        titleMediumEmphasized = dialogTitle,
        titleSmallEmphasized = rowTime,
        bodyLargeEmphasized = body.copy(fontWeight = FontWeight.Medium),
        bodyMediumEmphasized = body.copy(fontWeight = FontWeight.Medium),
        bodySmallEmphasized = meta.copy(fontWeight = FontWeight.Medium),
        labelLargeEmphasized = button.copy(fontWeight = FontWeight.Bold),
        labelMediumEmphasized = labelMedium.copy(fontWeight = FontWeight.Bold),
        labelSmallEmphasized = tag,
    )
}
