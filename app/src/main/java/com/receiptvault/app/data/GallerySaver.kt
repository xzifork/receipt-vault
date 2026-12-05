package com.receiptvault.app.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.storage.StorageManager
import android.provider.MediaStore
import android.system.ErrnoException
import android.system.OsConstants
import android.util.Log
import com.receiptvault.app.R
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** One page to copy: its stored [file], 1-based [number], the [displayName] and [mimeType] the copy gets. */
data class GalleryPage(val number: Int, val file: File, val displayName: String, val mimeType: String)

/** How a save to the gallery ended. */
sealed interface GallerySaveResult {
    /** Every page is in the gallery. */
    data class Saved(val count: Int) : GallerySaveResult

    /**
     * Not enough storage (free space checked first, or a write failed with ENOSPC); nothing of this attempt is left.
     * [bytesToFree] is how much more space the pages need, when the free space is known; null otherwise.
     */
    data class NoSpace(val bytesToFree: Long?) : GallerySaveResult

    /** Any other failure; what this attempt wrote was deleted (best effort while publishing). */
    data object Failed : GallerySaveResult
}

/**
 * Save to gallery (step ④c, docs/plans/step-4c-share-receipt.md, section 10.2): writes a copy of chosen receipt pages,
 * byte for byte, into the album [relativePath] of the primary volume's images collection (`Pictures/Receipt Vault`;
 * the debug app's is `Pictures/Receipt Vault Debug`, see [relativePathFor]), the one narrow exception to hard
 * constraint 2 besides the user-started ZIP export. The originals stay in `filesDir`; nothing is
 * written anywhere else, no permission is needed (an app adds its own images from Android 10).
 *
 * All or nothing, as far as Android allows:
 * 1. Free space below the pages' total size is "not enough space" before anything is inserted.
 * 2. Each page in page order is inserted with its display name, MIME type, `RELATIVE_PATH` and `IS_PENDING = 1` (no
 *    `DATE_TAKEN`: the gallery dates the copy from the image's own metadata, otherwise the save time; plan Q12 b), the
 *    stored file is streamed into it, and the item is read back in full and its size compared with the stored file's
 *    (size only: Android may remove location data from what an app reads back).
 * 3. Only when every page is written and checked is each item published (`IS_PENDING = 0`).
 * Any failure or cancellation before publishing deletes every item this attempt inserted, in [NonCancellable].
 * Publishing and its clean-up run entirely in [NonCancellable]; a failure there deletes this attempt's items too (best
 * effort; one already published may stay, logged). A crash or process death leaves pending items, which Android removes
 * after about a week.
 *
 * Item URIs: an insert must return a `media` URI with a positive id; the saver then builds the item's URI itself, the
 * collection URI plus that id ([ContentUris.withAppendedId]), adds it to this attempt's list at once and uses only that
 * URI to write, read back, publish and delete, so it never depends on how MediaStore spells the URI it returns.
 *
 * Delete guard: only URIs from this attempt's own list of inserted items are ever deleted, each exactly the collection
 * URI plus a positive id, with no selection; the collection itself is never deleted on, so earlier copies are never
 * touched. The app keeps no record of gallery copies and never reads, changes or deletes one afterwards.
 *
 * @param imagesCollection the primary volume's images collection, or null when there is no primary volume.
 * @param relativePath the album the copies go to ([relativePathFor]).
 * @param freeBytes the primary volume's usable space; null, 0 or less counts as unknown (then only ENOSPC reports
 *   "no space").
 */
class GallerySaver(
    private val resolver: ContentResolver,
    private val imagesCollection: () -> Uri?,
    private val freeBytes: () -> Long?,
    private val relativePath: String,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    constructor(context: Context) : this(
        resolver = context.applicationContext.contentResolver,
        imagesCollection = { primaryImagesCollection(context.applicationContext) },
        freeBytes = { primaryFreeBytes(context.applicationContext) },
        relativePath = relativePathFor(context),
    )

    /** Saves [pages] (readable pages of one receipt, in page order) to the gallery. Cancellable until it publishes. */
    suspend fun save(pages: List<GalleryPage>): GallerySaveResult = withContext(ioDispatcher) {
        if (pages.isEmpty()) return@withContext GallerySaveResult.Failed
        val collection = imagesCollection() ?: run {
            Log.w(TAG, "No primary volume; nothing saved")
            return@withContext GallerySaveResult.Failed
        }
        val needed = pages.sumOf { it.file.length() }
        val free = knownFreeBytes()
        if (free != null && free < needed) {
            Log.w(TAG, "Not enough space: $free bytes free, $needed needed")
            return@withContext GallerySaveResult.NoSpace(needed - free)
        }
        val inserted = mutableListOf<Uri>()
        try {
            for (page in pages) {
                ensureActive()
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, page.displayName)
                    put(MediaStore.MediaColumns.MIME_TYPE, page.mimeType)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val returned = resolver.insert(collection, values) ?: throw IOException("The gallery refused page ${page.number}")
                val item = itemUriOf(collection, returned)
                    ?: throw IOException("The gallery returned $returned for page ${page.number}, not a media item")
                inserted += item
                val written = copy(page, item)
                val readBack = sizeOf(item)
                if (readBack != written) throw IOException("Page ${page.number}: wrote $written bytes, read back $readBack")
            }
        } catch (e: Throwable) {
            withContext(NonCancellable) { deleteOwn(collection, inserted) }
            if (e is CancellationException) throw e
            Log.w(TAG, "Save to gallery failed; this attempt's items were deleted", e)
            return@withContext if (isNoSpace(e)) noSpace(needed) else GallerySaveResult.Failed
        }
        withContext(NonCancellable) { publish(collection, inserted, needed) }
    }

    /** The usable space when it can be read and is positive; null when unknown. */
    private fun knownFreeBytes(): Long? = try {
        freeBytes()?.takeIf { it > 0 }
    } catch (e: RuntimeException) {
        Log.w(TAG, "Could not read the free space", e)
        null
    }

    /** "No space", with how much to free when the free space is known and below [needed]. */
    private fun noSpace(needed: Long): GallerySaveResult.NoSpace {
        val free = knownFreeBytes()
        return GallerySaveResult.NoSpace(if (free != null && free < needed) needed - free else null)
    }

    /** Streams the stored file into [item]; returns the number of bytes, which must be the file's size. */
    private suspend fun copy(page: GalleryPage, item: Uri): Long = withContext(ioDispatcher) {
        val expected = page.file.length()
        var total = 0L
        FileInputStream(page.file).use { input ->
            val output = resolver.openOutputStream(item, "w") ?: throw IOException("No output stream for ${page.number}")
            output.use { out ->
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    total += read
                }
            }
        }
        if (total != expected) throw IOException("Page ${page.number} changed while it was copied")
        total
    }

    /** Reads [item] back in full and returns its size. */
    private suspend fun sizeOf(item: Uri): Long = withContext(ioDispatcher) {
        val input = resolver.openInputStream(item) ?: throw IOException("Cannot read back $item")
        var total = 0L
        input.use {
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                ensureActive()
                val read = it.read(buffer)
                if (read < 0) break
                total += read
            }
        }
        total
    }

    /** `IS_PENDING = 0` for every item; on a failure, this attempt's items are deleted (best effort). */
    private fun publish(collection: Uri, inserted: List<Uri>, needed: Long): GallerySaveResult = try {
        for (item in inserted) {
            val values = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            val updated = resolver.update(item, values, null, null)
            if (updated != 1) throw IOException("Could not publish $item ($updated rows)")
        }
        GallerySaveResult.Saved(inserted.size)
    } catch (e: Exception) {
        Log.e(TAG, "Publishing to the gallery failed; deleting this attempt's items (a published one may stay)", e)
        deleteOwn(collection, inserted)
        if (isNoSpace(e)) noSpace(needed) else GallerySaveResult.Failed
    }

    /** Deletes this attempt's own items, each only if it is exactly an item of [collection]; never the collection. */
    private fun deleteOwn(collection: Uri, inserted: List<Uri>) {
        for (item in inserted) {
            if (!isItemOf(collection, item)) {
                Log.e(TAG, "Refusing to delete $item: not an item of $collection")
                continue
            }
            try {
                val deleted = resolver.delete(item, null, null)
                if (deleted != 1) Log.w(TAG, "Deleting $item removed $deleted rows")
            } catch (e: Exception) {
                Log.w(TAG, "Could not delete $item; it stays (pending items are removed by Android)", e)
            }
        }
    }

    companion object {
        private const val TAG = "GallerySaver"
        private const val BUFFER_SIZE = 64 * 1024

        /**
         * The album (folder) the copies go to (plan Q8 a): `Pictures/` plus the string `gallery_album`, "Receipt Vault"
         * in the release app and "Receipt Vault Debug" in the debug app (`src/debug/res`), so test copies never land in
         * the real app's album.
         */
        fun relativePathFor(context: Context): String = "Pictures/" + context.getString(R.string.gallery_album)

        /**
         * The item URI for what an insert into [collection] [returned]: [collection] plus the returned id, when
         * [returned] is a `media` URI with a positive id; null otherwise.
         */
        fun itemUriOf(collection: Uri, returned: Uri): Uri? {
            if (returned.scheme != ContentResolver.SCHEME_CONTENT || returned.authority != MediaStore.AUTHORITY) return null
            val id = try {
                ContentUris.parseId(returned)
            } catch (e: RuntimeException) {
                return null
            }
            return if (id > 0) ContentUris.withAppendedId(collection, id) else null
        }

        /** True when [item] is exactly [collection] plus one positive id: no query, no fragment, nothing else. */
        fun isItemOf(collection: Uri, item: Uri): Boolean {
            val id = try {
                ContentUris.parseId(item)
            } catch (e: RuntimeException) {
                return false
            }
            return id > 0 && item == ContentUris.withAppendedId(collection, id)
        }

        /** True when [e] or one of its causes is ENOSPC (no space left on the device). */
        fun isNoSpace(e: Throwable): Boolean {
            var cause: Throwable? = e
            while (cause != null) {
                if (cause is ErrnoException && cause.errno == OsConstants.ENOSPC) return true
                val message = cause.message.orEmpty()
                if ("ENOSPC" in message || "No space left on device" in message) return true
                cause = cause.cause
            }
            return false
        }

        private fun primaryImagesCollection(context: Context): Uri? = try {
            if (MediaStore.VOLUME_EXTERNAL_PRIMARY in MediaStore.getExternalVolumeNames(context)) {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                null
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not read the external volumes", e)
            null
        }

        private fun primaryFreeBytes(context: Context): Long? = try {
            context.getSystemService(StorageManager::class.java)?.primaryStorageVolume?.directory?.usableSpace
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not read the free space of the primary volume", e)
            null
        }
    }
}
