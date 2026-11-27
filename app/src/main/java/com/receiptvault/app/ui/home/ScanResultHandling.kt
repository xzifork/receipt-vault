package com.receiptvault.app.ui.home

import android.app.Activity

/**
 * Decides which scanned pages to save from the document scanner's activity result.
 *
 * Anything but RESULT_OK (user cancel, or Google's screen failing to download the scanner module, which looks
 * the same), a missing result or zero pages means "save nothing", so cancelling never creates an empty receipt.
 * Otherwise the pages are returned in the scanner's order.
 */
fun <T> scannedPagesToSave(resultCode: Int, pages: List<T>?): List<T> =
    if (resultCode != Activity.RESULT_OK || pages.isNullOrEmpty()) emptyList() else pages.toList()
