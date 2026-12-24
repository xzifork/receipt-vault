package com.receiptvault.app

import android.app.Activity
import android.os.Bundle
import com.receiptvault.app.data.MlKitTextReader
import com.receiptvault.app.data.readWords
import java.io.File
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking

/** Reads every photo in the app's "ocr" folder as the app does and writes its words (the format is in Bench.kt). Only for lab.yml. */
class OcrActivity : Activity() {
    private val reader = MlKitTextReader()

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
        val page = runBlocking { readWords(photo, recognize = reader::read) } ?: error("cannot be decoded")
        val words = page.words.joinToString("") { "${it.text}\u0001${it.corners.joinToString(" ")}\u0001${it.confidence}\n" }
        return "#V app ${page.width} ${page.height} ${System.currentTimeMillis() - start}\n$words"
    }
}
