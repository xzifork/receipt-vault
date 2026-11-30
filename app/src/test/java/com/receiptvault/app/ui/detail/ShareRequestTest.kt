package com.receiptvault.app.ui.detail

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.ReceiptFiles
import com.receiptvault.app.testutil.clearFileProviderRootCache
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.pngBytes
import com.receiptvault.app.testutil.webpBytes
import com.receiptvault.app.ui.home.HomeListItem
import com.receiptvault.app.ui.home.ReceiptRow
import com.receiptvault.app.ui.home.receiptListItems
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.file.Files
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The share of one receipt (docs/plans/step-4c-share-receipt.md, sections 1, 2 and 7): which pages, the names other
 * apps see, the MIME types, the pages left out, and the intent with its grant.
 */
@RunWith(AndroidJUnit4::class)
class ShareRequestTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val files = ReceiptFiles(context.filesDir, context.cacheDir)
    private val receiptUuid = "3f2c8a9e-5b1d-4c7e-9a0f-1e2d3c4b5a69"
    private val losAngeles = ZoneId.of("America/Los_Angeles")

    /** Tue, Nov 3, 2026, 7:10 PM in Los Angeles. */
    private val capturedAt = Instant.parse("2026-11-04T03:10:00Z").toEpochMilli()

    @Before
    fun setUp() {
        clearFileProviderRootCache()
        files.receiptsRoot.deleteRecursively()
    }

    @After
    fun tearDown() {
        files.receiptsRoot.deleteRecursively()
    }

    /** Stores a page with [bytes] under a new page name with [extension] and returns its file. */
    private fun storedPage(bytes: ByteArray = jpegBytes(), extension: String = "jpg"): File =
        files.pageFile(receiptUuid, "${UUID.randomUUID()}.$extension").apply {
            parentFile!!.mkdirs()
            writeBytes(bytes)
        }

    private fun plan(pageFiles: List<File?>, zone: ZoneId = losAngeles) =
        ShareRequest.plan(ShareRequest.checkPages(pageFiles), capturedAt, zone)

    private fun ready(pageFiles: List<File?>, zone: ZoneId = losAngeles) = plan(pageFiles, zone) as SharePlan.Ready

    // --- Names ---

    @Test
    fun onePage_isNamedByTheReceiptsDateAndTime() {
        val page = storedPage()
        val shared = ready(listOf(page)).pages.single()
        assertEquals("receipt-2026-11-03-1910.jpg", shared.displayName)
        assertEquals("image/jpeg", shared.mimeType)
        assertEquals(page, shared.file)
    }

    @Test
    fun severalPages_carryPageNOfM() {
        val plan = ready(List(3) { storedPage() })
        assertEquals(
            listOf(
                "receipt-2026-11-03-1910-page-1-of-3.jpg",
                "receipt-2026-11-03-1910-page-2-of-3.jpg",
                "receipt-2026-11-03-1910-page-3-of-3.jpg",
            ),
            plan.pages.map { it.displayName },
        )
        assertEquals(listOf(1, 2, 3), plan.pages.map { it.number })
        assertEquals(emptyList<Int>(), plan.leftOut)
        assertEquals(3, plan.total)
    }

    @Test
    fun fromTenPages_theNumberIsZeroPadded_soNamesSortInPageOrder() {
        fun name(number: Int, total: Int) = ShareRequest.displayName(capturedAt, losAngeles, number, total, "jpg")
        assertEquals("receipt-2026-11-03-1910-page-9-of-9.jpg", name(9, 9))
        assertEquals("receipt-2026-11-03-1910-page-01-of-12.jpg", name(1, 12))
        assertEquals("receipt-2026-11-03-1910-page-12-of-12.jpg", name(12, 12))
        assertEquals("receipt-2026-11-03-1910-page-001-of-100.jpg", name(1, 100))
        val names = (1..12).map { name(it, 12) }
        assertEquals(names, names.sorted())
        assertEquals(12, ready(List(12) { storedPage() }).pages.map { it.displayName }.sorted().distinct().size)
    }

    /**
     * The phone's current zone decides the date and time, as in the list: near midnight the same receipt is on another
     * day in another zone, and the name says the day the list shows.
     */
    @Test
    fun theNameUsesThePhonesCurrentZone_theSameDayAsTheList() {
        val lateEvening = Instant.parse("2026-11-04T07:30:00Z").toEpochMilli()
        val page = storedPage()
        val tokyo = ZoneId.of("Asia/Tokyo")
        fun nameIn(zone: ZoneId) =
            (ShareRequest.plan(ShareRequest.checkPages(listOf(page)), lateEvening, zone) as SharePlan.Ready)
                .pages.single().displayName
        fun listDayIn(zone: ZoneId) = receiptListItems(listOf(ReceiptRow(1, "u", lateEvening, 1, page)), zone)
            .filterIsInstance<HomeListItem.Receipt>().single().dayOfMonth

        assertEquals("receipt-2026-11-03-2330.jpg", nameIn(losAngeles))
        assertEquals(3, listDayIn(losAngeles))
        assertEquals("receipt-2026-11-04-1630.jpg", nameIn(tokyo))
        assertEquals(4, listDayIn(tokyo))
    }

    @Test
    fun eachPageKeepsItsOwnFormat_andMixedFormatsShareAsAnyImage() {
        val plan = ready(listOf(storedPage(jpegBytes(), "jpg"), storedPage(pngBytes(), "png"), storedPage(webpBytes(), "webp")))
        assertEquals(listOf("image/jpeg", "image/png", "image/webp"), plan.pages.map { it.mimeType })
        assertEquals(
            listOf("jpg", "png", "webp"),
            plan.pages.map { it.displayName.substringAfterLast('.') },
        )
        assertEquals("image/*", plan.mimeType)
        assertEquals("image/png", ready(listOf(storedPage(pngBytes(), "png"), storedPage(pngBytes(), "png"))).mimeType)
        // HEIC is shared as HEIC (the stored original); this check never decodes it.
        val heic = ready(listOf(storedPage(byteArrayOf(1, 2, 3), "heic"))).pages.single()
        assertEquals("image/heic", heic.mimeType)
        assertEquals("receipt-2026-11-03-1910.heic", heic.displayName)
    }

    // --- Pages that cannot be read ---

    @Test
    fun missingEmptyNonRegularAndUnopenablePages_areLeftOut_theOthersKeepTheirNumbers() {
        val good1 = storedPage()
        val missing = files.pageFile(receiptUuid, "${UUID.randomUUID()}.jpg")
        val empty = storedPage(ByteArray(0))
        val directory = files.pageFile(receiptUuid, "${UUID.randomUUID()}.jpg").apply { mkdirs() }
        // Opening it fails (as a file without read permission does for a normal user; tests may run as root).
        val unopenable = storedPage()
        val link = files.pageFile(receiptUuid, "${UUID.randomUUID()}.jpg").also {
            Files.createSymbolicLink(it.toPath(), good1.toPath())
        }
        val good2 = storedPage()
        val checks = ShareRequest.checkPages(listOf(good1, missing, empty, directory, unopenable, link, null, good2)) { file ->
            ShareRequest.isReadable(file) { if (it == unopenable) throw IOException("Permission denied") else FileInputStream(it) }
        }

        val plan = ShareRequest.plan(checks, capturedAt, losAngeles) as SharePlan.Ready

        assertEquals(listOf(true, false, false, false, false, false, false, true), checks.map { it.readable })
        assertEquals(listOf(1, 8), plan.pages.map { it.number })
        assertEquals(listOf(2, 3, 4, 5, 6, 7), plan.leftOut)
        assertEquals(8, plan.total)
        assertEquals(
            listOf("receipt-2026-11-03-1910-page-1-of-8.jpg", "receipt-2026-11-03-1910-page-8-of-8.jpg"),
            plan.pages.map { it.displayName },
        )
        // The real check opens a readable file.
        assertTrue(ShareRequest.isReadable(good2))
        assertFalse(ShareRequest.isReadable(unopenable) { throw SecurityException("denied") })
    }

    @Test
    fun aPageThatFailsTheHeaderCheck_isStillShared() {
        // Not an image this phone can decode, but the stored original: another app or computer may show it.
        val undecodable = storedPage(ByteArray(64) { 0x55 })
        val plan = ready(listOf(undecodable))
        assertEquals(undecodable, plan.pages.single().file)
        assertEquals(emptyList<Int>(), plan.leftOut)
    }

    @Test
    fun noReadablePage_orNoStoredPages_isNoImages() {
        assertEquals(SharePlan.NoImages, plan(listOf(files.pageFile(receiptUuid, "${UUID.randomUUID()}.jpg"), null)))
        assertEquals(SharePlan.NoImages, plan(emptyList()))
    }

    // --- The intent ---

    private fun streams(intent: Intent): List<Uri> = when (intent.action) {
        Intent.ACTION_SEND -> listOfNotNull(intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
        else -> intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
    }

    private fun clipUris(clip: ClipData): List<Uri> = (0 until clip.itemCount).map { clip.getItemAt(it).uri }

    private fun assertOnlyImages(intent: Intent) {
        assertFalse(intent.hasExtra(Intent.EXTRA_TEXT))
        assertFalse(intent.hasExtra(Intent.EXTRA_SUBJECT))
        assertFalse(intent.hasExtra(Intent.EXTRA_HTML_TEXT))
        assertFalse(intent.hasExtra(Intent.EXTRA_TITLE))
        assertNull(intent.data)
        assertEquals(setOf(Intent.EXTRA_STREAM), intent.extras!!.keySet())
    }

    @Test
    fun onePage_isActionSend_withOneStream_itsExactType_andOnlyAReadGrant() {
        val plan = ready(listOf(storedPage(pngBytes(), "png")))
        val intent = ShareRequest.sendIntent(context, plan)

        assertEquals(Intent.ACTION_SEND, intent.action)
        assertEquals("image/png", intent.type)
        val uri = streams(intent).single()
        assertEquals("content", uri.scheme)
        assertEquals("${context.packageName}.share", uri.authority)
        assertEquals(listOf(uri), clipUris(intent.clipData!!))
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, intent.flags)
        assertOnlyImages(intent)
    }

    @Test
    fun severalPages_areActionSendMultiple_inPageOrder_everyUriInTheClip() {
        val pages = listOf(storedPage(), storedPage(), storedPage())
        val plan = ready(pages)
        val intent = ShareRequest.sendIntent(context, plan)

        assertEquals(Intent.ACTION_SEND_MULTIPLE, intent.action)
        assertEquals("image/jpeg", intent.type)
        val uris = streams(intent)
        assertEquals(3, uris.size)
        assertEquals(pages.map { it.name }, uris.map { it.lastPathSegment })
        assertEquals(plan.pages.map { it.displayName }, uris.map { it.getQueryParameter("displayName") })
        assertEquals(uris, clipUris(intent.clipData!!))
        assertEquals(listOf("image/jpeg"), (0 until intent.clipData!!.description.mimeTypeCount).map { intent.clipData!!.description.getMimeType(it) })
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, intent.flags)
        assertOnlyImages(intent)
    }

    @Test
    fun mixedFormats_shareAsAnyImage_andTheClipNamesEachType() {
        val plan = ready(listOf(storedPage(jpegBytes(), "jpg"), storedPage(pngBytes(), "png")))
        val intent = ShareRequest.sendIntent(context, plan)
        assertEquals("image/*", intent.type)
        val description = intent.clipData!!.description
        assertEquals(setOf("image/jpeg", "image/png"), (0 until description.mimeTypeCount).map { description.getMimeType(it) }.toSet())
    }

    @Test
    fun theChooserCarriesTheSendIntent_theTitle_theClip_andOnlyTheReadGrant() {
        val plan = ready(listOf(storedPage(), storedPage()))
        val chooser = ShareRequest.chooserIntent(context, plan, "Share receipt")

        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        assertEquals("Share receipt", chooser.getCharSequenceExtra(Intent.EXTRA_TITLE).toString())
        val inner = chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(Intent.ACTION_SEND_MULTIPLE, inner.action)
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, inner.flags)
        assertEquals(streams(inner), clipUris(chooser.clipData!!))
        val grants = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, chooser.flags and grants)
    }

    @Test
    fun leftOutPages_areNotInTheIntent() {
        val first = storedPage()
        val third = storedPage()
        val plan = ready(listOf(first, files.pageFile(receiptUuid, "${UUID.randomUUID()}.jpg"), third))
        val uris = streams(ShareRequest.sendIntent(context, plan))
        assertEquals(listOf(first.name, third.name), uris.map { it.lastPathSegment })
        assertEquals(
            listOf("receipt-2026-11-03-1910-page-1-of-3.jpg", "receipt-2026-11-03-1910-page-3-of-3.jpg"),
            uris.map { it.getQueryParameter("displayName") },
        )
    }
}
