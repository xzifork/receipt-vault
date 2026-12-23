package com.receiptvault.app

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.os.Bundle
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Reads every image in the app's "ocr" folder with text recognition, in several variants, and writes the words. */
class OcrActivity : Activity() {
    private val client by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val variants = (intent.getStringExtra("variants") ?: "base").split(',')
        val dir = getExternalFilesDir("ocr")!!
        thread {
            dir.listFiles()!!.filter { it.extension.lowercase() in setOf("jpg", "png", "jpeg", "webp") }.sorted().forEach { f ->
                val out = File(dir, f.name + ".words")
                if (out.exists()) return@forEach
                val sb = StringBuilder()
                try {
                    if (variants == listOf("app")) {
                        // The app's own decoding and enlarging.
                        val t = System.currentTimeMillis()
                        val (page, rotation) = appDecode(f)
                        val body = StringBuilder()
                        read(page, rotation, 1f, 0f, 0f, body)
                        val size = if (rotation % 180 == 0) "${page.width} ${page.height}" else "${page.height} ${page.width}"
                        out.writeText("#V app $size ${System.currentTimeMillis() - t}\n$body")
                        Log.i("OCRX", f.name)
                        return@forEach
                    }
                    val (page, rotation) = decode(f)
                    for (v in variants) {
                        val t = System.currentTimeMillis()
                        val w = page.width
                        val h = page.height
                        val upright = if (rotation % 180 == 0) "$w $h" else "$h $w"
                        val body = StringBuilder()
                        when {
                            v == "base" -> read(page, rotation, 1f, 0f, 0f, body)
                            v == "up2" -> read(scaled(page, 2f), rotation, 2f, 0f, 0f, body)
                            v == "down2" -> read(scaled(page, 0.5f), rotation, 0.5f, 0f, 0f, body)
                            // "fit3": up to 3 times as large, at most 12 megapixels; then "c" contrast, "s" sharpened, "g" grey.
                            v.startsWith("fit") -> {
                                val k = min(v[3].digitToInt().toFloat(), sqrt(12e6f / (w.toFloat() * h)))
                                var b = if (k > 1f) scaled(page, k) else page
                                if ('g' in v) b = coloured(b, 1f, 0f)
                                if ('c' in v) b = stretched(b)
                                if ('s' in v) b = sharpened(b)
                                read(b, rotation, max(k, 1f), 0f, 0f, body)
                            }
                            // Turned level (from the first reading), then enlarged; only when the text is not level.
                            v == "level2" -> {
                                val a = angle(sb.toString().substringAfter("#V base").substringBefore("\n#V "))
                                if (a == null || rotation != 0 || abs(a) < 2) continue
                                val k = min(2f, sqrt(12e6f / (w.toFloat() * h)))
                                val m = Matrix().apply { postScale(max(k, 1f), max(k, 1f)); postRotate(-a) }
                                val b = Bitmap.createBitmap(page, 0, 0, w, h, m, true)
                                body.append("#A $a ${b.width} ${b.height}\n")
                                read(b, 0, 1f, 0f, 0f, body)
                            }
                            // Overlapping pieces along the long side, each 1.5 times as long as wide.
                            v.startsWith("tile") && rotation == 0 && h > 1.8 * w -> {
                                val s = v.removePrefix("tile").toFloat()
                                val len = (w * 1.5).roundToInt()
                                val n = ceil((h - len) / (len * 0.8)).toInt() + 1
                                for (i in 0 until n) {
                                    val y = if (n == 1) 0 else ((h - len).toLong() * i / (n - 1)).toInt()
                                    val piece = Bitmap.createBitmap(page, 0, y, w, min(len, h - y))
                                    body.append("#T $y ${piece.height}\n")
                                    read(if (s == 1f) piece else scaled(piece, s), 0, s, 0f, y.toFloat(), body)
                                }
                            }
                            else -> continue
                        }
                        sb.append("#V $v $upright ${System.currentTimeMillis() - t}\n").append(body)
                    }
                } catch (e: Throwable) {
                    sb.append("#E $e\n")
                }
                File(dir, f.name + ".tmp").apply { writeText(sb.toString()); renameTo(out) }
                Log.i("OCRX", f.name)
            }
            File(dir, "DONE").writeText("")
            Log.i("OCRX", "DONE")
        }
    }

    /** PageRecognition's private decode, run on an instance without its other parts, which it does not use. */
    private fun appDecode(file: File): Pair<Bitmap, Int> {
        val type = com.receiptvault.app.data.PageRecognition::class.java
        val unsafe = Class.forName("sun.misc.Unsafe")
        val theUnsafe = unsafe.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        val reader = unsafe.getMethod("allocateInstance", Class::class.java).invoke(theUnsafe, type)
        type.getDeclaredField("maxPixels").apply { isAccessible = true }.set(reader, com.receiptvault.app.data.PageRecognition.MAX_PIXELS)
        val decoded = type.getDeclaredMethod("decode", File::class.java, Boolean::class.javaPrimitiveType).apply { isAccessible = true }
            .invoke(reader, file, true)!!
        fun <T> get(name: String): T {
            val field = decoded.javaClass.getDeclaredField(name).apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST") return field.get(decoded) as T
        }
        return get<Bitmap>("bitmap") to get<Int>("rotationDegrees")
    }

    /** The median angle of the words in degrees, or null. */
    private fun angle(words: String): Float? {
        val a = words.split('\n').mapNotNull { l ->
            val p = l.split('\u0001'); if (p.size < 3 || p[0].length < 3) return@mapNotNull null
            val c = p[1].split(' ').map { it.toDouble() }
            Math.toDegrees(atan2(c[3] - c[1], c[2] - c[0]))
        }.sorted()
        return a.getOrNull(a.size / 2)?.toFloat()
    }

    private fun coloured(b: Bitmap, gain: Float, add: Float): Bitmap {
        val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        val m = ColorMatrix().apply { setSaturation(0f); postConcat(ColorMatrix(floatArrayOf(gain, 0f, 0f, 0f, add, 0f, gain, 0f, 0f, add, 0f, 0f, gain, 0f, add, 0f, 0f, 0f, 1f, 0f))) }
        Canvas(out).drawBitmap(b, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(m) })
        return out
    }

    /** Grey, with the darkest and lightest hundredth stretched to black and white. */
    private fun stretched(b: Bitmap): Bitmap {
        val small = Bitmap.createScaledBitmap(b, 200, 200, true); val px = IntArray(40000); small.getPixels(px, 0, 200, 0, 0, 200, 200)
        val l = px.map { (Color.red(it) * 0.3f + Color.green(it) * 0.59f + Color.blue(it) * 0.11f) }.sorted()
        val lo = l[400]; val hi = max(l[39000], lo + 20)
        val gain = 255f / (hi - lo)
        return coloured(b, gain, -lo * gain)
    }

    private fun sharpened(b: Bitmap): Bitmap {
        val w = b.width; val h = b.height; val p = IntArray(w * h); b.getPixels(p, 0, w, 0, 0, w, h)
        val g = IntArray(w * h) { val c = p[it]; (Color.red(c) * 77 + Color.green(c) * 151 + Color.blue(c) * 28) shr 8 }
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            val v = (g[i] * 3 - (g[i - 1] + g[i + 1] + g[i - w] + g[i + w]) / 2).coerceIn(0, 255)
            p[i] = Color.rgb(v, v, v)
        }
        return Bitmap.createBitmap(p, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun scaled(b: Bitmap, s: Float) = Bitmap.createScaledBitmap(b, (b.width * s).roundToInt(), (b.height * s).roundToInt(), true)

    private fun read(b: Bitmap, rotation: Int, scale: Float, dx: Float, dy: Float, out: StringBuilder) {
        val text = Tasks.await(client.process(InputImage.fromBitmap(b, rotation)))
        var n = 0
        for (block in text.textBlocks) for (line in block.lines) {
            n++
            for (e in line.elements) {
                val c = e.cornerPoints ?: continue
                out.append(e.text).append('\u0001')
                    .append(c.joinToString(" ") { "${it.x / scale + dx} ${it.y / scale + dy}" })
                    .append('\u0001').append("%.3f %.3f %d".format(e.confidence, line.confidence, n)).append('\n')
            }
        }
    }

    /** The same as the app's own decoding (PageRecognition). */
    private fun decode(file: File): Pair<Bitmap, Int> {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (bounds.outWidth.toLong() / sample * (bounds.outHeight.toLong() / sample) > 12_000_000L) sample *= 2
        val bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })!!
        val exif = try { ExifInterface(file) } catch (e: Exception) { null }
        val flipped = if (exif?.isFlipped == true) {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { preScale(-1f, 1f) }, false)
        } else {
            bitmap
        }
        return flipped to (exif?.rotationDegrees ?: 0)
    }
}
