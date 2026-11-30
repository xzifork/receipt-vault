package com.receiptvault.app.data

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption

/**
 * Lends receipt images to the app the owner picks in Android's share sheet (step 4c,
 * docs/plans/step-4c-share-receipt.md, section 2): read only, page files only, nothing written.
 *
 * - Declared in the manifest with authority `<packageName>.share`, not exported and with `grantUriPermissions`, so
 *   another app reaches only the pages a share granted it. Its paths file (`res/xml/share_paths.xml`) has exactly one
 *   root, `filesDir/receipts/`: the database, `db-backups/`, `staging/`, `pending-deletes/`, preferences and caches
 *   have no URI at all, and [FileProvider] refuses any path whose canonical form leaves the root.
 * - Defence in depth, even if a grant were wrong: [openFile] opens only in mode `"r"` (any other mode throws
 *   [SecurityException]); [delete] deletes nothing; [insert] and [update] throw. [openFile], [query] and [getType]
 *   accept only `receipts/<receipt-uuid>/<page-uuid>.<ext>` exactly ([ReceiptFiles.isCanonicalUuid],
 *   [ReceiptFiles.isValidPageFileName]) and refuse anything else ([openFile] with [FileNotFoundException], [query]
 *   with [IllegalArgumentException], [getType] with null); [openFile] serves only a regular file (never a link or a
 *   directory).
 * - [getType] decides from the name alone and never looks at the file (it can be called without a grant).
 * - The name other apps see is the share's `displayName` query parameter ([FileProvider.getUriForFile] with a display
 *   name), accepted only when it has the shared name's form ([isValidDisplayName]); otherwise the stored file name.
 *
 * It never touches the database or the app's container, so a process that another app starts in the background to
 * read a shared image only serves the image (plan question Q5 a).
 */
class ReceiptShareProvider : FileProvider() {

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != READ_MODE) throw SecurityException("Receipt images are shared read-only")
        val page = pageOf(uri) ?: throw FileNotFoundException("Not a shared receipt page")
        val file = resolve(page) ?: throw FileNotFoundException("Not a shared receipt page")
        if (!Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)) throw FileNotFoundException("No such page")
        return super.openFile(page.canonicalUri, READ_MODE) ?: throw FileNotFoundException("No such page")
    }

    override fun openFile(uri: Uri, mode: String, signal: CancellationSignal?): ParcelFileDescriptor = openFile(uri, mode)

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        val page = pageOf(uri) ?: throw IllegalArgumentException("Not a shared receipt page")
        resolve(page) ?: throw IllegalArgumentException("Not a shared receipt page")
        val displayName = uri.getQueryParameter(DISPLAY_NAME_PARAMETER)
        val target = if (displayName != null && isValidDisplayName(displayName, page.fileName)) {
            page.canonicalUri.buildUpon().appendQueryParameter(DISPLAY_NAME_PARAMETER, displayName).build()
        } else {
            // FileProvider then reports the stored file name.
            page.canonicalUri
        }
        return super.query(target, projection, null, null, null)
    }

    override fun getType(uri: Uri): String? {
        val page = pageOf(uri) ?: return null
        return mimeTypeOf(page.fileName.substringAfterLast('.'))
    }

    /** Deletes nothing: [FileProvider.delete] would delete the file. */
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun insert(uri: Uri, values: ContentValues?): Uri =
        throw UnsupportedOperationException("Receipt images are shared read-only")

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("Receipt images are shared read-only")

    /** A page this provider may serve, with the URI rebuilt from its validated parts (no query, no fragment). */
    private class PageRef(val authority: String, val receiptUuid: String, val fileName: String) {
        val canonicalUri: Uri = Uri.Builder()
            .scheme(ContentResolver.SCHEME_CONTENT)
            .authority(authority)
            .path("/$ROOT_NAME/$receiptUuid/$fileName")
            .build()
    }

    /** The page [uri] names, or null unless it is exactly `content://<authority>/receipts/<uuid>/<page>`. */
    private fun pageOf(uri: Uri): PageRef? {
        val authority = authority(requireContext())
        if (uri.scheme != ContentResolver.SCHEME_CONTENT || uri.authority != authority) return null
        val segments = uri.pathSegments
        if (segments.size != 3 || segments[0] != ROOT_NAME) return null
        val receiptUuid = segments[1]
        val fileName = segments[2]
        if (!ReceiptFiles.isCanonicalUuid(receiptUuid) || !ReceiptFiles.isValidPageFileName(fileName)) return null
        // Only the plain form: no encoded characters, no empty or extra segments.
        if (uri.encodedPath != "/$ROOT_NAME/$receiptUuid/$fileName") return null
        return PageRef(authority, receiptUuid, fileName)
    }

    /** The page's file, through [ReceiptFiles]' canonical containment check; null when it would leave receipts/. */
    private fun resolve(page: PageRef): File? {
        val context = requireContext()
        return try {
            ReceiptFiles(context.filesDir, context.cacheDir).pageFile(page.receiptUuid, page.fileName)
        } catch (e: IllegalArgumentException) {
            null
        } catch (e: IOException) {
            null
        }
    }

    companion object {
        /** The paths file's single root name (`res/xml/share_paths.xml`): the first segment of every shared URI. */
        const val ROOT_NAME = "receipts"

        /** The query parameter [FileProvider.getUriForFile] uses for a display name. */
        private const val DISPLAY_NAME_PARAMETER = "displayName"

        private const val READ_MODE = "r"

        /** The pattern of a shared page's name: `receipt-2026-11-03-1910.jpg`, `…-page-1-of-3.jpg`. */
        private val DISPLAY_NAME = Regex("""receipt-\d{4}-\d{2}-\d{2}-\d{4}(-page-\d{1,6}-of-\d{1,6})?\.(jpg|png|webp|heic)""")

        /** This app's share authority, `<packageName>.share` (the manifest's `${applicationId}.share`). */
        fun authority(context: Context): String = "${context.packageName}.share"

        /**
         * The MIME type of a page with [extension], set explicitly (not from the phone's MimeTypeMap); null for an
         * extension that is not a page format.
         */
        fun mimeTypeOf(extension: String): String? = when (extension) {
            ReceiptFiles.EXTENSION_JPG -> "image/jpeg"
            ReceiptFiles.EXTENSION_PNG -> "image/png"
            ReceiptFiles.EXTENSION_WEBP -> "image/webp"
            ReceiptFiles.EXTENSION_HEIC -> "image/heic"
            else -> null
        }

        /** True when [displayName] has the shared name's form and the same extension as the stored [fileName]. */
        fun isValidDisplayName(displayName: String, fileName: String): Boolean =
            DISPLAY_NAME.matches(displayName) && displayName.substringAfterLast('.') == fileName.substringAfterLast('.')
    }
}
