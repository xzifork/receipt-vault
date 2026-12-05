package com.receiptvault.app.data

import android.app.Application
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.system.ErrnoException
import android.system.OsConstants
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.testutil.FakeMediaStore
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.pngBytes
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Save to gallery's MediaStore sequence (docs/plans/step-4c-share-receipt.md, sections 10.2 and 10.6), against a fake
 * MediaStore whose bytes live outside `filesDir` and `cacheDir`: pending inserts in page order with exactly the planned
 * values, byte-for-byte copies, publishing only after every page is written and checked, clean-up of exactly this
 * attempt's items on every failure and on cancellation, publishing never interrupted, "no space", and the delete guard.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class GallerySaverTest {

    @get:Rule
    val gallery = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val files = ReceiptFiles(context.filesDir, context.cacheDir)
    private val receiptUuid = "3f2c8a9e-5b1d-4c7e-9a0f-1e2d3c4b5a69"
    private lateinit var media: FakeMediaStore
    private var earlier = 0L
    private var collection: Uri? = FakeMediaStore.COLLECTION
    private var free: Long? = 1L shl 40

    @Before
    fun setUp() {
        files.receiptsRoot.deleteRecursively()
        media = FakeMediaStore.install(gallery.newFolder("media"))
        earlier = media.addEarlierCopy("receipt-2026-10-01-0900.jpg", byteArrayOf(1, 2, 3))
    }

    @After
    fun tearDown() {
        files.receiptsRoot.deleteRecursively()
    }

    private fun saver() = GallerySaver(context.contentResolver, { collection }, { free }, GallerySaver.relativePathFor(context))

    private fun page(number: Int, total: Int, bytes: ByteArray = jpegBytes(color = 0xFF000000.toInt() + number), extension: String = "jpg"): GalleryPage {
        val file = files.pageFile(receiptUuid, "${UUID.randomUUID()}.$extension").apply {
            parentFile!!.mkdirs()
            writeBytes(bytes)
        }
        val mime = if (extension == "png") "image/png" else "image/jpeg"
        return GalleryPage(number, file, "receipt-2026-11-03-1910-page-$number-of-$total.$extension", mime)
    }

    private fun threePages() = listOf(page(1, 3), page(2, 3, pngBytes(), "png"), page(3, 3))

    private fun save(pages: List<GalleryPage>): GallerySaveResult = runBlocking { saver().save(pages) }

    private fun ours(): List<Long> = media.items.keys.filter { it != earlier }

    private fun assertOnlyThisAttemptsItemsDeleted(expected: List<Long>) {
        assertEquals(expected.map { ContentUris.withAppendedId(FakeMediaStore.COLLECTION, it) to null }, media.deletes)
        assertTrue("The earlier copy must stay", earlier in media.items)
        assertEquals(emptyList<Long>(), ours())
        assertTrue("Nothing is published", media.calls.none { it.startsWith("update") })
    }

    private fun assertEarlierCopyUntouched() {
        assertTrue(earlier in media.items)
        assertFalse(media.items.getValue(earlier).pending)
        assertArrayEquals(byteArrayOf(1, 2, 3), media.fileOf(earlier).readBytes())
        assertTrue(media.calls.none { it.contains(" $earlier ") || it.endsWith("/$earlier selection=null") })
    }

    @Test
    fun everyPage_isInsertedPendingInPageOrder_copiedByteForByte_thenAllArePublished() {
        val pages = threePages()

        val result = save(pages)

        assertEquals(GallerySaveResult.Saved(3), result)
        val ids = ours()
        assertEquals(3, ids.size)
        ids.zip(pages).forEach { (id, page) ->
            val values = media.items.getValue(id).values
            assertEquals(
                setOf(
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.MIME_TYPE,
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    MediaStore.MediaColumns.IS_PENDING,
                ),
                values.keySet(),
            )
            assertEquals(page.displayName, values.getAsString(MediaStore.MediaColumns.DISPLAY_NAME))
            assertEquals(page.mimeType, values.getAsString(MediaStore.MediaColumns.MIME_TYPE))
            assertEquals("Pictures/Receipt Vault Debug", values.getAsString(MediaStore.MediaColumns.RELATIVE_PATH))
            assertEquals(1, values.getAsInteger(MediaStore.MediaColumns.IS_PENDING))
            assertFalse("No DATE_TAKEN (plan Q12 b)", values.containsKey(MediaStore.MediaColumns.DATE_TAKEN))
            assertArrayEquals(page.file.readBytes(), media.fileOf(id).readBytes())
            assertFalse("Published", media.items.getValue(id).pending)
        }
        // Every page is inserted, written and read back before the first is published; then all are published.
        val (i1, i2, i3) = ids
        assertEquals(
            listOf(
                "insert 1", "open $i1 w", "open $i1 r",
                "insert 2", "open $i2 w", "open $i2 r",
                "insert 3", "open $i3 w", "open $i3 r",
                "update $i1 0 selection=null", "update $i2 0 selection=null", "update $i3 0 selection=null",
            ),
            media.calls,
        )
        assertEquals(emptyList<Pair<Uri, String?>>(), media.deletes)
        assertEarlierCopyUntouched()
    }

    @Test
    fun aRefusedInsert_deletesExactlyThisAttemptsItems() {
        media.insertResult = { n, normal -> if (n == 3) null else normal }
        val idsBefore = media.items.keys.toSet()

        assertEquals(GallerySaveResult.Failed, save(threePages()))

        assertEquals(3, media.calls.count { it.startsWith("insert") })
        // The two items this attempt inserted (ids after the earlier copy) are deleted one by one, without a selection.
        val expected = listOf(earlier + 1, earlier + 2)
        assertOnlyThisAttemptsItemsDeleted(expected)
        assertEquals(idsBefore, media.items.keys.toSet())
        assertEarlierCopyUntouched()
    }

    @Test
    fun aWriteFailingWithNoSpace_reportsNoSpace_andDeletesThisAttemptsItems() {
        // /dev/full fails every write with ENOSPC, as a full volume does.
        media.openForWrite = { id ->
            if (id == earlier + 2) {
                ParcelFileDescriptor.open(File("/dev/full"), ParcelFileDescriptor.MODE_WRITE_ONLY)
            } else {
                ParcelFileDescriptor.open(
                    media.fileOf(id),
                    ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE,
                )
            }
        }

        // The free space reading (1 TiB here) is not below the pages' size, so how much to free is unknown.
        assertEquals(GallerySaveResult.NoSpace(null), save(threePages()))

        assertOnlyThisAttemptsItemsDeleted(listOf(earlier + 1, earlier + 2))
        assertEarlierCopyUntouched()
    }

    @Test
    fun lessFreeSpaceThanThePages_isNoSpace_withHowMuchToFree_beforeAnythingIsInserted() {
        val pages = threePages()
        free = pages.sumOf { it.file.length() } - 1_000

        assertEquals(GallerySaveResult.NoSpace(1_000), save(pages))

        assertEquals(emptyList<String>(), media.calls)
        assertEarlierCopyUntouched()
    }

    /**
     * Unit tests run against the debug app, whose copies go to its own album so test pictures never land in the real
     * app's album; the release app's album stays "Receipt Vault" (the main resource, read from the source here).
     */
    @Test
    fun theAlbum_isReceiptVaultDebugInTheDebugApp_andReceiptVaultInTheReleaseApp() {
        assertEquals("Pictures/Receipt Vault Debug", GallerySaver.relativePathFor(context))
        val main = File("src/main/res/values/strings.xml").readText()
        assertTrue(main.contains("<string name=\"gallery_album\" translatable=\"false\">Receipt Vault</string>"))
    }

    /** A free-space reading of 0 (or none, or one that fails) means "unknown", never "no space". */
    @Test
    fun anUnknownFreeSpace_doesNotStopTheSave() {
        for (reading in listOf<() -> Long?>({ 0L }, { null }, { -1L }, { throw SecurityException("statfs") })) {
            val saver = GallerySaver(context.contentResolver, { collection }, reading, GallerySaver.relativePathFor(context))
            assertEquals(GallerySaveResult.Saved(3), runBlocking { saver.save(threePages()) })
        }
    }

    @Test
    fun anEnospcWithAnUnknownFreeSpace_isNoSpace_withoutAnAmount() {
        free = 0
        media.openForWrite = { ParcelFileDescriptor.open(File("/dev/full"), ParcelFileDescriptor.MODE_WRITE_ONLY) }

        assertEquals(GallerySaveResult.NoSpace(null), save(threePages()))

        assertOnlyThisAttemptsItemsDeleted(listOf(earlier + 1))
    }

    @Test
    fun anotherWriteFailure_isFailed_andDeletesThisAttemptsItems() {
        media.openForWrite = { id -> throw FileNotFoundException("Item $id cannot be written") }

        assertEquals(GallerySaveResult.Failed, save(threePages()))

        assertOnlyThisAttemptsItemsDeleted(listOf(earlier + 1))
        assertEarlierCopyUntouched()
    }

    @Test
    fun aSizeCheckThatFails_isFailed_andDeletesThisAttemptsItems() {
        // The second item reads back one byte short.
        media.openForRead = { id ->
            val file = media.fileOf(id)
            if (id == earlier + 2) {
                val short = File(file.path + ".short").apply { writeBytes(file.readBytes().copyOf(file.length().toInt() - 1)) }
                ParcelFileDescriptor.open(short, ParcelFileDescriptor.MODE_READ_ONLY)
            } else {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            }
        }

        assertEquals(GallerySaveResult.Failed, save(threePages()))

        assertOnlyThisAttemptsItemsDeleted(listOf(earlier + 1, earlier + 2))
    }

    @Test
    fun aPageFileRemovedMeanwhile_failsTheAttempt_andDeletesThisAttemptsItems() {
        val pages = threePages()
        media.onInsert = { n -> if (n == 2) pages[1].file.delete() }

        assertEquals(GallerySaveResult.Failed, save(pages))

        assertOnlyThisAttemptsItemsDeleted(listOf(earlier + 1, earlier + 2))
    }

    @Test
    fun noPrimaryVolume_isFailed_withoutTouchingTheGallery() {
        collection = null

        assertEquals(GallerySaveResult.Failed, save(threePages()))

        assertEquals(emptyList<String>(), media.calls)
    }

    @Test
    fun aCancellationBeforePublishing_deletesThisAttemptsItems() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        media.onInsert = { n ->
            if (n == 2) {
                entered.countDown()
                release.await(10, TimeUnit.SECONDS)
            }
        }
        runBlocking {
            val job = async(Dispatchers.Default) { saver().save(threePages()) }
            assertTrue(entered.await(10, TimeUnit.SECONDS))
            job.cancel()
            release.countDown()
            val outcome = runCatching { withTimeout(10_000) { job.await() } }
            assertTrue(outcome.exceptionOrNull() is CancellationException)
        }

        assertOnlyThisAttemptsItemsDeleted(listOf(earlier + 1, earlier + 2))
        assertEquals(2, media.calls.count { it.startsWith("insert") })
        assertEarlierCopyUntouched()
    }

    @Test
    fun publishing_isNotInterruptedByACancellation() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        media.onUpdate = { id ->
            if (id == earlier + 1) {
                entered.countDown()
                release.await(10, TimeUnit.SECONDS)
            }
        }
        runBlocking {
            val job = async(Dispatchers.Default) { saver().save(threePages()) }
            assertTrue(entered.await(10, TimeUnit.SECONDS))
            job.cancel()
            release.countDown()
            runCatching { withTimeout(10_000) { job.await() } }
        }

        val ids = ours()
        assertEquals(3, ids.size)
        ids.forEach { assertFalse("Item $it is published", media.items.getValue(it).pending) }
        assertEquals(emptyList<Pair<Uri, String?>>(), media.deletes)
    }

    @Test
    fun aFailureWhilePublishing_deletesThisAttemptsItems_bestEffort() {
        media.updateResult = { id -> if (id == earlier + 2) 0 else 1 }

        assertEquals(GallerySaveResult.Failed, save(threePages()))

        // All three of this attempt's items, the first already published, are deleted; the earlier copy is not.
        assertEquals(
            (1..3).map { ContentUris.withAppendedId(FakeMediaStore.COLLECTION, earlier + it) to null },
            media.deletes,
        )
        assertEquals(emptyList<Long>(), ours())
        assertEarlierCopyUntouched()
    }

    /**
     * The saver builds each item's URI itself (collection + the returned id), so a URI MediaStore spells differently
     * (the `external` volume, or the `files` table) still saves, and every later call uses collection + id.
     */
    @Test
    fun aDifferentlySpelledItemUri_stillSaves_andEveryCallUsesCollectionPlusId() {
        for (spelling in listOf("content://media/external/images/media/%d", "content://media/external_primary/file/%d")) {
            media.calls.clear()
            media.insertResult = { _, normal -> Uri.parse(spelling.format(ContentUris.parseId(normal))) }

            assertEquals(GallerySaveResult.Saved(3), save(threePages()))

            assertTrue(media.calls.filter { it.startsWith("update") }.size == 3)
        }
        ours().forEach { assertFalse(media.items.getValue(it).pending) }
        assertTrue(media.deletes.isEmpty())
    }

    @Test
    fun aDifferentlySpelledItemUri_isDeletedAsCollectionPlusId_whenTheSaveFails() {
        media.insertResult = { n, normal ->
            if (n == 3) null else Uri.parse("content://media/external/images/media/${ContentUris.parseId(normal)}")
        }

        assertEquals(GallerySaveResult.Failed, save(threePages()))

        // Deleted as collection + id, never with the returned spelling, never with a selection.
        assertOnlyThisAttemptsItemsDeleted(listOf(earlier + 1, earlier + 2))
    }

    /** The delete guard: an insert result without a positive `media` id fails the save and is never deleted on. */
    @Test
    fun anInsertResultWithoutAMediaId_failsTheSave_andTheCollectionIsNeverDeletedOn() {
        val strange = listOf(
            FakeMediaStore.COLLECTION,
            FakeMediaStore.COLLECTION.buildUpon().appendQueryParameter("x", "1").build(),
            Uri.parse("${FakeMediaStore.COLLECTION}/0"),
            Uri.parse("${FakeMediaStore.COLLECTION}/abc"),
            Uri.parse("content://com.example.other/images/5"),
        )
        for (uri in strange) {
            media.deletes.clear()
            var k = 0
            media.insertResult = { _, normal -> if (++k == 2) uri else normal }

            assertEquals(GallerySaveResult.Failed, save(threePages()))

            // Only the first, well-formed item of this attempt is deleted.
            assertEquals(1, media.deletes.size)
            val (deleted, selection) = media.deletes.single()
            assertEquals(null, selection)
            assertTrue(GallerySaver.isItemOf(FakeMediaStore.COLLECTION, deleted))
            assertTrue(earlier in media.items)
        }
    }

    @Test
    fun itemUriOf_buildsCollectionPlusId_fromAnyMediaSpelling() {
        val c = FakeMediaStore.COLLECTION
        assertEquals(Uri.parse("$c/42"), GallerySaver.itemUriOf(c, Uri.parse("$c/42")))
        assertEquals(Uri.parse("$c/42"), GallerySaver.itemUriOf(c, Uri.parse("content://media/external/images/media/42")))
        assertEquals(Uri.parse("$c/42"), GallerySaver.itemUriOf(c, Uri.parse("content://media/external_primary/file/42")))
        assertEquals(null, GallerySaver.itemUriOf(c, c))
        assertEquals(null, GallerySaver.itemUriOf(c, Uri.parse("$c/0")))
        assertEquals(null, GallerySaver.itemUriOf(c, Uri.parse("content://other/images/media/42")))
        assertEquals(null, GallerySaver.itemUriOf(c, Uri.parse("file:///sdcard/42")))
    }

    @Test
    fun isItemOf_acceptsOnlyTheCollectionPlusAPositiveId() {
        val c = FakeMediaStore.COLLECTION
        assertTrue(GallerySaver.isItemOf(c, Uri.parse("$c/42")))
        assertFalse(GallerySaver.isItemOf(c, c))
        assertFalse(GallerySaver.isItemOf(c, Uri.parse("$c/0")))
        assertFalse(GallerySaver.isItemOf(c, Uri.parse("$c/-3")))
        assertFalse(GallerySaver.isItemOf(c, Uri.parse("$c/abc")))
        assertFalse(GallerySaver.isItemOf(c, Uri.parse("$c/42?x=1")))
        assertFalse(GallerySaver.isItemOf(c, Uri.parse("$c/42#f")))
        assertFalse(GallerySaver.isItemOf(c, Uri.parse("$c/7/42")))
        assertFalse(GallerySaver.isItemOf(c, Uri.parse("content://media/external_primary/images/42")))
        assertFalse(GallerySaver.isItemOf(c, Uri.parse("content://other/external_primary/images/media/42")))
    }

    @Test
    fun noSpace_isRecognisedFromEnospc() {
        assertTrue(GallerySaver.isNoSpace(ErrnoException("write", OsConstants.ENOSPC)))
        assertTrue(GallerySaver.isNoSpace(IOException("write failed: ENOSPC (No space left on device)")))
        assertTrue(GallerySaver.isNoSpace(IOException("copy", ErrnoException("write", OsConstants.ENOSPC))))
        assertFalse(GallerySaver.isNoSpace(IOException("write failed: EIO (I/O error)")))
        assertFalse(GallerySaver.isNoSpace(ErrnoException("write", OsConstants.EIO)))
    }

    /** Hard constraint 2: the copies go to the gallery only; nothing is written under filesDir or cacheDir. */
    @Test
    fun aSaveWritesNothingUnderFilesDirOrCacheDir() {
        val pages = threePages()
        val before = snapshot()

        assertEquals(GallerySaveResult.Saved(3), save(pages))

        assertEquals(before, snapshot())
        assertFalse(gallery.root.canonicalPath.startsWith(context.filesDir.canonicalPath))
        assertFalse(gallery.root.canonicalPath.startsWith(context.cacheDir.canonicalPath))
    }

    private fun snapshot(): Map<String, Pair<Long, Long>> = listOf(context.filesDir, context.cacheDir).flatMap { root ->
        root.walkTopDown().map { "${root.name}/${it.relativeTo(root).path}" to ((if (it.isFile) it.length() else -1L) to it.lastModified()) }
    }.toMap()
}
