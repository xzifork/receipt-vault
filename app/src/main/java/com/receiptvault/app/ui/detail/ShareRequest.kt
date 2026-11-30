package com.receiptvault.app.ui.detail

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.core.content.FileProvider
import com.receiptvault.app.data.ReceiptShareProvider
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One stored page of a receipt, as checked when Share is tapped. */
data class SharePageCheck(
    /** The page's 1-based number in the receipt (its place in page order). */
    val number: Int,
    /** Where the page is stored (its validated path), or null when its stored name is invalid. */
    val file: File?,
    /** The file exists, is a regular file, is not empty and opens for reading ([ShareRequest.isReadable]). */
    val readable: Boolean,
)

/** A page that is shared: its file, the name other apps see, and its MIME type. */
@Immutable
data class SharedPage(val number: Int, val file: File, val displayName: String, val mimeType: String)

/** What tapping Share leads to. */
sealed interface SharePlan {
    /** No page can be read, or the receipt has no stored pages: "No images to share.", no share sheet. */
    data object NoImages : SharePlan

    /**
     * The readable [pages] in page order, of the receipt's [total] stored pages; [leftOut] are the numbers of the pages
     * that cannot be read (empty: every page is shared without a question).
     */
    @Immutable
    data class Ready(val pages: List<SharedPage>, val total: Int, val leftOut: List<Int>) : SharePlan {
        /** The share's type: the pages' common MIME type, or the generic image type when their formats differ. */
        val mimeType: String get() = pages.map { it.mimeType }.distinct().singleOrNull() ?: ShareRequest.MIXED_IMAGES
    }
}

/**
 * Builds the share of one receipt (docs/plans/step-4c-share-receipt.md, section 2): which pages, the names other apps
 * see, their MIME types and the pages left out ([plan], pure), the page check ([checkPages], file reads only), and the
 * intent ([chooserIntent], which needs a Context to turn files into [ReceiptShareProvider] URIs).
 *
 * Nothing is written: the other app reads the stored originals through a temporary, read-only grant. Save to gallery
 * (plan section 10) uses the same page check, names and "N of M" logic ([checkPages], [plan]).
 */
object ShareRequest {

    /** `2026-11-03-1910`: the shared names' date and 24-hour time, always with ASCII digits. */
    private val NAME_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("uuuu-MM-dd-HHmm", Locale.ROOT)

    /**
     * Checks every stored page in page order ([files]: their stored paths, null for an invalid stored name) with
     * [isReadable] (replaced only by tests). Reads the file system; call it off the main thread.
     */
    fun checkPages(
        files: List<File?>,
        isReadable: (File) -> Boolean = { ShareRequest.isReadable(it) },
    ): List<SharePageCheck> =
        files.mapIndexed { index, file -> SharePageCheck(index + 1, file, file != null && isReadable(file)) }

    /**
     * A page can be shared when its file exists, is a regular file (not a link or a directory), is not empty and opens
     * for reading ([open]; replaced only by tests). ③a's header check is not used: a page this phone cannot decode is
     * still the stored original, and another app may show it (`docs/DECISIONS.md`, "Gallery import").
     */
    fun isReadable(file: File, open: (File) -> InputStream = ::FileInputStream): Boolean = try {
        val path = file.toPath()
        Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) &&
            Files.size(path) > 0 &&
            open(file).use { true }
    } catch (e: IOException) {
        false
    } catch (e: SecurityException) {
        false
    }

    /**
     * The share of a receipt whose stored pages were checked as [pages] (in page order), captured at
     * [capturedAtMillis], with names in [zone] (the phone's current zone, as the list shows the receipt). Pages that
     * cannot be read are left out; the others keep their original numbers in their names.
     */
    fun plan(pages: List<SharePageCheck>, capturedAtMillis: Long, zone: ZoneId): SharePlan {
        val total = pages.size
        val shared = pages.mapNotNull { page ->
            val file = page.file?.takeIf { page.readable } ?: return@mapNotNull null
            val extension = file.name.substringAfterLast('.', missingDelimiterValue = "")
            val mimeType = ReceiptShareProvider.mimeTypeOf(extension) ?: return@mapNotNull null
            SharedPage(page.number, file, displayName(capturedAtMillis, zone, page.number, total, extension), mimeType)
        }
        if (shared.isEmpty()) return SharePlan.NoImages
        val sharedNumbers = shared.mapTo(HashSet()) { it.number }
        return SharePlan.Ready(shared, total, pages.map { it.number }.filterNot { it in sharedNumbers })
    }

    /**
     * The name other apps see for page [number] of [total]: `receipt-2026-11-03-1910.jpg` for a one-page receipt,
     * `receipt-2026-11-03-1910-page-1-of-3.jpg` otherwise, zero-padded from 10 pages (`page-01-of-12`) so the names
     * sort in page order. The date and time are the capture time in [zone].
     */
    fun displayName(capturedAtMillis: Long, zone: ZoneId, number: Int, total: Int, extension: String): String {
        val time = NAME_TIME.format(Instant.ofEpochMilli(capturedAtMillis).atZone(zone))
        val page = if (total > 1) {
            val width = if (total >= 10) total.toString().length else 1
            "-page-${number.toString().padStart(width, '0')}-of-$total"
        } else {
            ""
        }
        return "receipt-$time$page.$extension"
    }

    /**
     * The share intent: `ACTION_SEND` with one stream for one page, `ACTION_SEND_MULTIPLE` with the streams in page
     * order for several; [SharePlan.Ready.mimeType] as its type; every URI in its ClipData (so the grant covers all of
     * them through the chooser); `FLAG_GRANT_READ_URI_PERMISSION` as its only flag; no text.
     */
    fun sendIntent(context: Context, plan: SharePlan.Ready): Intent {
        val authority = ReceiptShareProvider.authority(context)
        val uris: List<Uri> = plan.pages.map { FileProvider.getUriForFile(context, authority, it.file, it.displayName) }
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.single())
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
        intent.type = plan.mimeType
        val mimeTypes = plan.pages.map { it.mimeType }.distinct().toTypedArray()
        intent.clipData = ClipData(null, mimeTypes, ClipData.Item(uris.first())).apply {
            uris.drop(1).forEach { addItem(ClipData.Item(it)) }
        }
        // Replaces every flag: read only; never write, persistable or prefix grants.
        intent.flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
        return intent
    }

    /** Android's share sheet for [plan], titled [title] (Android may not show a title for images). */
    fun chooserIntent(context: Context, plan: SharePlan.Ready, title: CharSequence): Intent =
        Intent.createChooser(sendIntent(context, plan), title)

    /** The share's type when the pages' formats differ. */
    internal const val MIXED_IMAGES = "image/*"
}
