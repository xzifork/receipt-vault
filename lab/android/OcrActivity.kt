package com.receiptvault.app

import android.app.Activity
import android.graphics.Bitmap
import android.os.Bundle
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.receiptvault.app.data.PageRecognition
import java.io.File
import kotlin.concurrent.thread

/** Reads every photo in the app's "ocr" folder as the app does and writes its words (the format is in Bench.kt). Only for lab.yml. */
class OcrActivity : Activity() {
    private val client by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dir = getExternalFilesDir("ocr")!!
        thread {
            dir.listFiles()!!.filter { it.extension.lowercase() in setOf("jpg", "png", "jpeg", "webp") }.sorted().forEach { photo ->
                val words = File(dir, photo.name + ".words")
                if (words.exists()) return@forEach
                val text = try { read(photo) } catch (e: Throwable) { "#V app 1 1 0\n#E $e\n" }
                File(dir, photo.name + ".tmp").apply { writeText(text); renameTo(words) }
            }
            File(dir, "DONE").writeText("")
        }
    }

    private fun read(photo: File): String {
        val start = System.currentTimeMillis()
        val (bitmap, rotation) = decode(photo)
        val out = StringBuilder()
        Tasks.await(client.process(InputImage.fromBitmap(bitmap, rotation))).textBlocks.flatMap { it.lines }.forEach { line ->
            line.elements.forEach { word ->
                val corners = word.cornerPoints ?: return@forEach
                out.append("${word.text}\u0001${corners.joinToString(" ") { "${it.x.toFloat()} ${it.y.toFloat()}" }}\u0001")
                    .append("%.3f %.3f\n".format(word.confidence, line.confidence))
            }
        }
        val size = if (rotation % 180 == 0) "${bitmap.width} ${bitmap.height}" else "${bitmap.height} ${bitmap.width}"
        return "#V app $size ${System.currentTimeMillis() - start}\n$out"
    }

    /** PageRecognition's private decode, run on an instance without its other parts, which it does not use. */
    private fun decode(file: File): Pair<Bitmap, Int> {
        val type = PageRecognition::class.java
        val unsafe = Class.forName("sun.misc.Unsafe")
        val theUnsafe = unsafe.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        val reader = unsafe.getMethod("allocateInstance", Class::class.java).invoke(theUnsafe, type)
        type.getDeclaredField("maxPixels").apply { isAccessible = true }.set(reader, PageRecognition.MAX_PIXELS)
        val decoded = type.getDeclaredMethod("decode", File::class.java, Boolean::class.javaPrimitiveType).apply { isAccessible = true }
            .invoke(reader, file, true)!!
        fun get(name: String): Any? = decoded.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(decoded)
        return get("bitmap") as Bitmap to get("rotationDegrees") as Int
    }
}
