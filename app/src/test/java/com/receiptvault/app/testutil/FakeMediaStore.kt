package com.receiptvault.app.testutil

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import java.io.File
import java.io.FileNotFoundException
import org.robolectric.Robolectric

/**
 * A stand-in for Android's MediaStore under the `media` authority (Robolectric has none), for Save to gallery's tests
 * (docs/plans/step-4c-share-receipt.md, section 10.5, R9). It keeps each item's values and pending state and stores its
 * bytes in [dir], which the test puts outside `filesDir` and `cacheDir`, and records every call in [calls] in order, so
 * a test can prove the saver's call sequence, values and clean-up. Items it already holds ([addEarlierCopy]) stand for
 * copies saved earlier.
 *
 * The hooks let a test fail or hold single steps: [insertResult] decides what an insert returns, [onInsert] and
 * [onUpdate] run before the call is recorded (a test can block them), [openForWrite] and [openForRead] decide which
 * file a write or read uses (for example `/dev/full` for "no space").
 */
class FakeMediaStore : ContentProvider() {

    /** One item: the values it was inserted with, and whether it is still pending. */
    class Item(val values: ContentValues, var pending: Boolean)

    lateinit var dir: File
    val items = sortedMapOf<Long, Item>()
    val calls = mutableListOf<String>()

    /** Every delete as (URI, selection). */
    val deletes = mutableListOf<Pair<Uri, String?>>()
    private var nextId = 100L
    private var inserts = 0

    /** What insert number [n] (1-based) returns, given the URI it would normally return; null refuses. */
    var insertResult: (n: Int, normal: Uri) -> Uri? = { _, normal -> normal }
    var onInsert: (n: Int) -> Unit = {}
    var onUpdate: (id: Long) -> Unit = {}

    /** The number of rows an update of item [id] reports (1 = updated). */
    var updateResult: (id: Long) -> Int = { 1 }
    var openForWrite: (id: Long) -> ParcelFileDescriptor = { id ->
        ParcelFileDescriptor.open(
            fileOf(id),
            ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE,
        )
    }
    var openForRead: (id: Long) -> ParcelFileDescriptor = { id ->
        ParcelFileDescriptor.open(fileOf(id), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    fun fileOf(id: Long) = File(dir, "item-$id")

    fun bytesOf(uri: Uri): ByteArray = fileOf(ContentUris.parseId(uri)).readBytes()

    /** An item already in the gallery (a copy saved earlier), published. */
    fun addEarlierCopy(name: String, bytes: ByteArray): Long {
        val id = nextId++
        items[id] = Item(ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, name) }, pending = false)
        fileOf(id).writeBytes(bytes)
        return id
    }

    override fun onCreate(): Boolean = true

    override fun insert(uri: Uri, values: ContentValues?): Uri? {
        val n = ++inserts
        onInsert(n)
        calls += "insert $n"
        val id = nextId++
        val result = insertResult(n, ContentUris.withAppendedId(uri, id))
        if (result != null) {
            items[id] = Item(ContentValues(values), pending = values?.getAsInteger(MediaStore.MediaColumns.IS_PENDING) == 1)
        }
        return result
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val id = ContentUris.parseId(uri)
        if (id !in items) throw FileNotFoundException("No item $uri")
        calls += "open $id $mode"
        return if ('w' in mode) openForWrite(id) else openForRead(id)
    }

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int {
        val id = ContentUris.parseId(uri)
        onUpdate(id)
        calls += "update $id ${values?.getAsInteger(MediaStore.MediaColumns.IS_PENDING)} selection=$selection"
        val item = items[id] ?: return 0
        val result = updateResult(id)
        if (result == 1) item.pending = values?.getAsInteger(MediaStore.MediaColumns.IS_PENDING) == 1
        return result
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
        calls += "delete $uri selection=$selection"
        deletes += uri to selection
        // A delete on anything but one item would remove every item: exactly what the delete guard must prevent.
        val id = runCatching { ContentUris.parseId(uri) }.getOrDefault(-1L)
        if (id <= 0) {
            val count = items.size
            items.clear()
            return count
        }
        return if (items.remove(id) != null) 1 else 0
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    companion object {
        /** The images collection the tests save to. */
        val COLLECTION: Uri = Uri.parse("content://media/external_primary/images/media")

        /** Registers a new fake for the `media` authority, storing its bytes in [dir]. */
        fun install(dir: File): FakeMediaStore =
            Robolectric.buildContentProvider(FakeMediaStore::class.java).create("media").get().also { it.dir = dir }
    }
}
