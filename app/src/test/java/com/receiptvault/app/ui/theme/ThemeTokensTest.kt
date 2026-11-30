package com.receiptvault.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards the theme tokens (docs/plans/step-4b-ui-polish.md, sections 2.6 and 6.3): every text style uses only the
 * weights 400, 500 and 700 and no font family (the phone's own font; owner decision), and every foreground/background
 * pair the design uses reaches WCAG AA (4.5:1) in light and dark, which also catches typos in the hex values.
 */
class ThemeTokensTest {

    private val allowedWeights = setOf(FontWeight.Normal, FontWeight.Medium, FontWeight.Bold)

    @Test
    fun theTypeScale_usesOnlyWeights400_500_700_andNoFontFamily() {
        val styles = DefaultReceiptVaultType.all()
        assertEquals(11, styles.size)
        styles.forEach { (name, style) -> assertStyle(name, style) }
    }

    @Test
    fun everyMaterialTypographyRole_usesOnlyWeights400_500_700_andNoFontFamily() {
        val styles = materialRoles(DefaultReceiptVaultType.toTypography())
        assertEquals(30, styles.size)
        styles.forEach { (name, style) -> assertStyle(name, style) }
    }

    @Test
    fun theSizesAndLineHeights_matchTheDesign() {
        val type = DefaultReceiptVaultType
        fun check(style: TextStyle, size: Float, lineHeight: Float, weight: FontWeight) {
            assertEquals(size, style.fontSize.value, 0.001f)
            assertEquals(lineHeight, style.lineHeight.value, 0.001f)
            assertEquals(weight, style.fontWeight)
        }
        check(type.surfaceTitle, 24f, 30f, FontWeight.Bold)
        check(type.dayStub, 22f, 24f, FontWeight.Bold)
        check(type.appBar, 19f, 24f, FontWeight.Bold)
        check(type.dialogTitle, 19f, 25f, FontWeight.Bold)
        check(type.rowTime, 15f, 20f, FontWeight.Bold)
        check(type.button, 14f, 20f, FontWeight.Medium)
        check(type.captureButton, 15f, 20f, FontWeight.Medium)
        check(type.body, 14f, 21f, FontWeight.Normal)
        check(type.meta, 12.5f, 18f, FontWeight.Normal)
        check(type.smallLabel, 11f, 14f, FontWeight.Medium)
        check(type.tag, 11f, 14f, FontWeight.Bold)
        // Numbers line up in the day stub and the row time.
        assertEquals(TABULAR_NUMBERS, type.dayStub.fontFeatureSettings)
        assertEquals(TABULAR_NUMBERS, type.rowTime.fontFeatureSettings)
    }

    @Test
    fun everyForegroundBackgroundPair_reachesAA_inLight() = assertPairs("light", LightReceiptVaultColors)

    @Test
    fun everyForegroundBackgroundPair_reachesAA_inDark() = assertPairs("dark", DarkReceiptVaultColors)

    @Test
    fun theLowestPair_isFadedInkOnAccentWashInDark_atAbout4_6() {
        val ratio = contrast(DarkReceiptVaultColors.fadedInk, DarkReceiptVaultColors.accentWash)
        assertEquals(4.6, ratio, 0.05)
    }

    @Test
    fun materialRoles_areMappedOntoTheTokens() {
        val light = LightReceiptVaultColors.toColorScheme(dark = false, inverseAccent = DarkReceiptVaultColors.accent)
        assertEquals(LightReceiptVaultColors.accent, light.primary)
        assertEquals(LightReceiptVaultColors.bg, light.background)
        assertEquals(LightReceiptVaultColors.surface, light.surface)
        assertEquals(LightReceiptVaultColors.tray, light.surfaceContainerHighest)
        assertEquals(LightReceiptVaultColors.red, light.error)
        assertEquals(LightReceiptVaultColors.snackbar, light.inverseSurface)
        // No role keeps Material's default purple.
        val dark = DarkReceiptVaultColors.toColorScheme(dark = true, inverseAccent = LightReceiptVaultColors.accent)
        val tokens = (tokenColors(LightReceiptVaultColors) + tokenColors(DarkReceiptVaultColors)).toSet()
        listOf(light, dark).forEach { scheme ->
            schemeColors(scheme).forEach { (role, color) -> assertTrue("$role is not a token: $color", color in tokens) }
        }
    }

    @Test
    fun theNeighbourPeek_standsOutFromTheDesk_inLight_andKeepsItsFadedLookInDark() {
        // Light: opaque paper with an outline darker than the desk, so the edge is visible on the light desk.
        assertEquals(1f, LightReceiptVaultColors.peek.alpha)
        assertTrue(LightReceiptVaultColors.peekLine.luminance() < LightReceiptVaultColors.desk.luminance())
        // Dark: unchanged, faded paper without an outline.
        assertEquals(Color.White.copy(alpha = 0.45f), DarkReceiptVaultColors.peek)
        assertEquals(Color.Transparent, DarkReceiptVaultColors.peekLine)
    }

    @Test
    fun imagesAreDimmedOnlyInDarkMode() {
        assertEquals(1f, LightReceiptVaultColors.imageDim)
        assertEquals(0.9f, DarkReceiptVaultColors.imageDim)
        assertNull(imageColorFilter(1f))
        assertTrue(imageColorFilter(0.9f) != null)
    }

    private fun assertStyle(name: String, style: TextStyle) {
        assertTrue("$name uses weight ${style.fontWeight}", style.fontWeight in allowedWeights)
        assertNull("$name sets a font family", style.fontFamily)
    }

    private fun assertPairs(mode: String, c: ReceiptVaultColors) {
        val pairs = listOf(
            "ink on bg" to (c.ink to c.bg),
            "ink on surface" to (c.ink to c.surface),
            "ink on tray" to (c.ink to c.tray),
            "ink on accent wash" to (c.ink to c.accentWash),
            "ink on red wash" to (c.ink to c.redWash),
            "ink on desk" to (c.ink to c.desk),
            "faded ink on bg" to (c.fadedInk to c.bg),
            "faded ink on surface" to (c.fadedInk to c.surface),
            "faded ink on tray" to (c.fadedInk to c.tray),
            "faded ink on accent wash" to (c.fadedInk to c.accentWash),
            "accent on bg" to (c.accent to c.bg),
            "accent on surface" to (c.accent to c.surface),
            "accent on accent wash" to (c.accent to c.accentWash),
            "on accent on accent" to (c.onAccent to c.accent),
            "red on bg" to (c.red to c.bg),
            "red on surface" to (c.red to c.surface),
            "red on red wash" to (c.red to c.redWash),
            "on red on red" to (c.onRed to c.red),
            "snackbar text on snackbar" to (c.snackbarText to c.snackbar),
            "bg on ink (ink-filled button)" to (c.bg to c.ink),
            // The pill is translucent glass, so it is checked as it looks over the desk.
            "pill text on pill over desk" to (c.pillText to c.pill.compositeOver(c.desk)),
        )
        pairs.forEach { (name, pair) ->
            val ratio = contrast(pair.first, pair.second)
            assertTrue("$mode: $name is only ${"%.2f".format(ratio)}:1", ratio >= 4.5)
        }
    }

    /** WCAG 2 contrast ratio of two opaque colours. */
    private fun contrast(a: Color, b: Color): Double {
        val la = a.luminance().toDouble()
        val lb = b.luminance().toDouble()
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    private fun tokenColors(c: ReceiptVaultColors) = listOf(
        c.bg, c.surface, c.tray, c.ink, c.fadedInk, c.hairline, c.accent, c.onAccent, c.accentWash, c.red, c.onRed,
        c.redWash, c.desk, c.paper, c.peek, c.peekLine, c.pill, c.pillText, c.scrim, c.snackbar, c.snackbarText,
        c.snackbarLine, c.disabled,
    )

    private fun schemeColors(s: androidx.compose.material3.ColorScheme) = mapOf(
        "primary" to s.primary, "onPrimary" to s.onPrimary, "primaryContainer" to s.primaryContainer,
        "onPrimaryContainer" to s.onPrimaryContainer, "inversePrimary" to s.inversePrimary,
        "secondary" to s.secondary, "onSecondary" to s.onSecondary, "secondaryContainer" to s.secondaryContainer,
        "onSecondaryContainer" to s.onSecondaryContainer, "tertiary" to s.tertiary, "onTertiary" to s.onTertiary,
        "tertiaryContainer" to s.tertiaryContainer, "onTertiaryContainer" to s.onTertiaryContainer,
        "background" to s.background, "onBackground" to s.onBackground, "surface" to s.surface,
        "onSurface" to s.onSurface, "surfaceVariant" to s.surfaceVariant, "onSurfaceVariant" to s.onSurfaceVariant,
        "surfaceTint" to s.surfaceTint, "inverseSurface" to s.inverseSurface, "inverseOnSurface" to s.inverseOnSurface,
        "error" to s.error, "onError" to s.onError, "errorContainer" to s.errorContainer,
        "onErrorContainer" to s.onErrorContainer, "outline" to s.outline, "outlineVariant" to s.outlineVariant,
        "scrim" to s.scrim, "surfaceBright" to s.surfaceBright, "surfaceDim" to s.surfaceDim,
        "surfaceContainer" to s.surfaceContainer, "surfaceContainerHigh" to s.surfaceContainerHigh,
        "surfaceContainerHighest" to s.surfaceContainerHighest, "surfaceContainerLow" to s.surfaceContainerLow,
        "surfaceContainerLowest" to s.surfaceContainerLowest, "primaryFixed" to s.primaryFixed,
        "primaryFixedDim" to s.primaryFixedDim, "onPrimaryFixed" to s.onPrimaryFixed,
        "onPrimaryFixedVariant" to s.onPrimaryFixedVariant, "secondaryFixed" to s.secondaryFixed,
        "secondaryFixedDim" to s.secondaryFixedDim, "onSecondaryFixed" to s.onSecondaryFixed,
        "onSecondaryFixedVariant" to s.onSecondaryFixedVariant, "tertiaryFixed" to s.tertiaryFixed,
        "tertiaryFixedDim" to s.tertiaryFixedDim, "onTertiaryFixed" to s.onTertiaryFixed,
        "onTertiaryFixedVariant" to s.onTertiaryFixedVariant,
    )

    private fun materialRoles(t: Typography) = mapOf(
        "displayLarge" to t.displayLarge, "displayMedium" to t.displayMedium, "displaySmall" to t.displaySmall,
        "headlineLarge" to t.headlineLarge, "headlineMedium" to t.headlineMedium, "headlineSmall" to t.headlineSmall,
        "titleLarge" to t.titleLarge, "titleMedium" to t.titleMedium, "titleSmall" to t.titleSmall,
        "bodyLarge" to t.bodyLarge, "bodyMedium" to t.bodyMedium, "bodySmall" to t.bodySmall,
        "labelLarge" to t.labelLarge, "labelMedium" to t.labelMedium, "labelSmall" to t.labelSmall,
        "displayLargeEmphasized" to t.displayLargeEmphasized,
        "displayMediumEmphasized" to t.displayMediumEmphasized,
        "displaySmallEmphasized" to t.displaySmallEmphasized,
        "headlineLargeEmphasized" to t.headlineLargeEmphasized,
        "headlineMediumEmphasized" to t.headlineMediumEmphasized,
        "headlineSmallEmphasized" to t.headlineSmallEmphasized,
        "titleLargeEmphasized" to t.titleLargeEmphasized,
        "titleMediumEmphasized" to t.titleMediumEmphasized,
        "titleSmallEmphasized" to t.titleSmallEmphasized,
        "bodyLargeEmphasized" to t.bodyLargeEmphasized,
        "bodyMediumEmphasized" to t.bodyMediumEmphasized,
        "bodySmallEmphasized" to t.bodySmallEmphasized,
        "labelLargeEmphasized" to t.labelLargeEmphasized,
        "labelMediumEmphasized" to t.labelMediumEmphasized,
        "labelSmallEmphasized" to t.labelSmallEmphasized,
    )
}
