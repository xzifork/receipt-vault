package com.receiptvault.app.testutil

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint

/** A white paper receipt with grey text lines, standing in for a scanned page in screenshots. */
fun fakeReceiptBitmap(width: Int = 240, height: Int = 320): Bitmap {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(android.graphics.Color.rgb(250, 249, 245))
    val paint = Paint().apply { color = android.graphics.Color.rgb(120, 120, 120) }
    val unit = width / 240f
    canvas.drawRect(70f * unit, 24f * unit, 170f * unit, 40f * unit, paint)
    var y = 70f * unit
    while (y < height - 30f * unit) {
        canvas.drawRect(24f * unit, y, 140f * unit, y + 8f * unit, paint)
        canvas.drawRect(180f * unit, y, 216f * unit, y + 8f * unit, paint)
        y += 22f * unit
    }
    return bitmap
}
