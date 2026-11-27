package com.receiptvault.app.testutil

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File

/** Real JPEG bytes (Robolectric native graphics), so decode checks behave as on a phone. */
fun jpegBytes(width: Int = 40, height: Int = 60, color: Int = Color.WHITE): ByteArray {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
    return ByteArrayOutputStream().use { out ->
        check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out))
        out.toByteArray()
    }
}

/** Writes [bytes] where the document scanner writes its output (our cacheDir) and returns its file:// URI. */
fun scannerOutputFile(context: Context, name: String, bytes: ByteArray): Uri {
    val dir = File(context.cacheDir, "mlkit_docscan_ui_client").apply { mkdirs() }
    val file = File(dir, name).apply { writeBytes(bytes) }
    return Uri.fromFile(file)
}

/** All regular files below [root], as paths relative to it, sorted. */
fun filesBelow(root: File): List<String> =
    root.walkTopDown().filter { it.isFile }.map { it.relativeTo(root).path }.sorted().toList()
