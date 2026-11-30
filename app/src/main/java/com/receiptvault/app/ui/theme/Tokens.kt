package com.receiptvault.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * Corner shapes (docs/plans/step-4b-ui-polish.md, section 2.6): rounder the higher the layer. No torn edges, zigzags
 * or "paper" shapes; the paper feel comes only from the receipt photos themselves.
 */
object ReceiptVaultShapes {
    /** Receipt images and thumbnails. */
    val image = RoundedCornerShape(2.dp)

    /** Regular buttons. */
    val button = RoundedCornerShape(12.dp)

    /** Small buttons (app-bar actions, Restore in a trash row, Edit note). */
    val buttonSmall = RoundedCornerShape(10.dp)

    /** The capture bar's Scan and Import. */
    val captureButton = RoundedCornerShape(14.dp)

    /** Cards on full-screen surfaces (stat rows, the "keep the app open" card) and choice tiles. */
    val card = RoundedCornerShape(12.dp)

    /** Dialogs. */
    val dialog = RoundedCornerShape(16.dp)

    /** Bottom sheets: only the top corners are rounded. */
    val sheet = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)

    /** The "New" tag and the problem-code chip. */
    val tag = RoundedCornerShape(6.dp)

    /** The snackbar. */
    val snackbar = RoundedCornerShape(12.dp)

    /** The 56 dp icon tile on the safety screens. */
    val iconTile = RoundedCornerShape(16.dp)
}

/** Spacing on a 4 dp grid (section 2.6). */
object ReceiptVaultSpacing {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 24.dp

    /** A list row's vertical padding. */
    val rowVertical = 8.dp

    /** A list row's horizontal padding. */
    val rowHorizontal = 12.dp

    /** Side margins of a screen's content (the design allows 12–16 dp). */
    val screenMargin = 16.dp

    /** The smallest touch target. */
    val touchTarget = 48.dp

    /** Height of the capture bar's buttons. */
    val captureButtonHeight = 56.dp
}

/** Material 3's shape roles mapped onto the tokens, for Material components that pick a role themselves. */
internal val ReceiptVaultMaterialShapes = Shapes(
    extraSmall = ReceiptVaultShapes.tag,
    small = ReceiptVaultShapes.buttonSmall,
    medium = ReceiptVaultShapes.button,
    large = ReceiptVaultShapes.dialog,
    extraLarge = RoundedCornerShape(22.dp),
)
