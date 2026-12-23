import com.receiptvault.app.data.LineReconstruction
import com.receiptvault.app.data.extraction.Reading
import com.receiptvault.app.data.extraction.ReceiptRules
import com.receiptvault.app.data.extraction.Region
import java.io.File
import java.time.LocalDate
import java.util.Locale

/**
 * OUT DIR...: rebuilds the rows of every DIR/<photo>.words and reads them with the app's rules, as a phone in the US would.
 * Writes one line per photo, its fields separated by \u0001 (score.py reads them).
 *
 * A .words file starts with "#V <variant> <width> <height> <ms>"; then one word per line: text, its four corners, and the
 * confidence of the word and of its line, separated by \u0001.
 */
fun main(args: Array<String>) {
    val photos = args.drop(1).flatMap { File(it).listFiles()!!.filter { file -> file.extension == "words" } }
    val lines = photos.sorted().parallelStream().map(::read).toList()
    File(args[0]).writeText(lines.joinToString("\n"))
}

private fun read(file: File): String {
    val lines = file.readLines()
    val (width, height) = lines.first().split(' ').drop(2).take(2).map { it.toInt() }
    val words = lines.drop(1).map { it.split('\u0001') }.filter { it.size > 1 }.map { (text, corners, confidence) ->
        LineReconstruction.Word(text, corners.split(' ').map(String::toFloat).toFloatArray(), confidence.substringBefore(' ').toFloat())
    }
    val page = LineReconstruction.rebuild(words, width, height)
    val rows = ReceiptRules.rows(page.text, page.confidences)
    val reading: Reading = ReceiptRules.read(rows, true, LocalDate.of(2026, 12, 23), Region.of(Locale.US))
    return listOf(
        file.nameWithoutExtension, reading.merchant.orEmpty(), reading.date.orEmpty(), reading.isDateUnsure,
        reading.total.orEmpty(), reading.isTotalUnsure, rows.joinToString("\u0002") { it.text },
    ).joinToString("\u0001")
}
