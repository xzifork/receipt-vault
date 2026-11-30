package com.receiptvault.app

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.DatabaseStatus
import com.receiptvault.app.data.GalleryPage
import com.receiptvault.app.data.GallerySaveResult
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.testutil.GalleryBackupTestApp
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.scannerOutputFile
import com.receiptvault.app.ui.backup.BackupTestTags
import com.receiptvault.app.ui.detail.GallerySaveTestTags
import com.receiptvault.app.ui.home.HomeTestTags
import java.io.FilterOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A save to the gallery that finishes while the backup job surface covers the list (an export running, or its result
 * showing) shows nothing until the surface is gone: its "Not enough space" dialog never appears over the surface.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = GalleryBackupTestApp::class)
class GallerySaveBackupSurfaceTest {

    @get:Rule(order = 0)
    val folder = TemporaryFolder()

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<MainActivity>()

    private val app get() = composeRule.activity.application as GalleryBackupTestApp
    private val container get() = app.container
    private val release = CountDownLatch(1)

    @After
    fun tearDown() {
        release.countDown()
        app.docs.cleanUp()
    }

    private fun noDialog() {
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(GallerySaveTestTags.NO_SPACE_DIALOG).assertCountEquals(0)
    }

    @Test
    fun aGalleryResult_waitsUntilTheBackupSurfaceIsGone() {
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.SCAN_FAB), timeoutMillis = 10_000)
        runBlocking {
            withTimeout(10_000) { container.databaseStatus.first { it == DatabaseStatus.READY } }
            container.receiptRepository.createReceipt(
                listOf(scannerOutputFile(composeRule.activity, "surface.jpg", jpegBytes())),
                ReceiptSource.SCAN,
            )
        }
        // An export held in its write step: the job surface covers the list.
        app.docs.wrapOutput = { out ->
            object : FilterOutputStream(out) {
                override fun write(b: ByteArray, off: Int, len: Int) {
                    release.await(20, TimeUnit.SECONDS)
                    out.write(b, off, len)
                }
            }
        }
        assertTrue(container.archiveJobs.startExport(app.docs.uri("backup.zip")))
        composeRule.waitUntilExactlyOneExists(hasTestTag(BackupTestTags.PROGRESS), timeoutMillis = 10_000)

        // A save to the gallery ends meanwhile with "Not enough space".
        val page = folder.newFile("page.jpg").apply { writeBytes(jpegBytes()) }
        assertTrue(container.galleryJobs.start(receiptId = 1, pages = listOf(GalleryPage(1, page, "p.jpg", "image/jpeg"))))
        composeRule.waitUntil(10_000) {
            composeRule.waitForIdle()
            container.galleryJobs.outcomes.value.isNotEmpty()
        }
        assertTrue(container.galleryJobs.outcomes.value.single().result is GallerySaveResult.NoSpace)
        noDialog()
        assertTrue("No screen has claimed it", container.galleryJobs.claims.value.isEmpty())

        // The export's result covers the list too.
        release.countDown()
        composeRule.waitUntilExactlyOneExists(hasText(composeRule.activity.getString(R.string.export_done_title)), timeoutMillis = 20_000)
        noDialog()

        // Done: the surface is gone, and the list shows the waiting result.
        composeRule.onNodeWithTag(BackupTestTags.OK).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(GallerySaveTestTags.NO_SPACE_DIALOG), timeoutMillis = 10_000)
        assertEquals(1, container.galleryJobs.outcomes.value.size)
    }
}
