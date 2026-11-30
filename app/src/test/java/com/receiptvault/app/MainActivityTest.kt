package com.receiptvault.app

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.DatabaseBackup
import com.receiptvault.app.data.DatabaseStatus
import com.receiptvault.app.data.ReceiptDatabase
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.testutil.installV1Fixture
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.pagesOfReceipt
import com.receiptvault.app.testutil.pngBytes
import com.receiptvault.app.testutil.readOnlyUserVersion
import com.receiptvault.app.testutil.registerContentUri
import com.receiptvault.app.testutil.scannerOutputFile
import com.receiptvault.app.ui.error.DatabaseBackupFailedTestTags
import com.receiptvault.app.ui.error.DatabaseErrorTestTags
import com.receiptvault.app.ui.components.DialogTestTags
import com.receiptvault.app.ui.home.HomeTestTags
import com.receiptvault.app.ui.home.HomeViewModel
import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The real app: database opened at start, home screen, first-scan hint, a saved receipt in the list, gallery import
 * through the photo picker's activity result, and the backup-failed screen when a required safety copy fails.
 */
@RunWith(AndroidJUnit4::class)
class MainActivityTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private val container get() = (composeRule.activity.application as ReceiptVaultApp).container

    private fun string(id: Int) = composeRule.activity.getString(id)

    private fun awaitHome() {
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.SCAN_FAB), timeoutMillis = 10_000)
    }

    @Test
    fun opensDatabaseAndShowsEmptyHome() {
        awaitHome()
        assertEquals(DatabaseStatus.READY, container.databaseStatus.value)
        composeRule.onNodeWithText(string(R.string.home_title)).assertIsDisplayed()
        composeRule.waitUntilExactlyOneExists(hasText(string(R.string.home_empty)), timeoutMillis = 10_000)
    }

    @Test
    fun firstScanTap_showsHintOnce_thenTriesToStartTheScanner() {
        awaitHome()
        assertTrue(!container.preferences.scanHintShown)

        composeRule.onNodeWithTag(HomeTestTags.SCAN_FAB).performClick()
        composeRule.onNodeWithText(string(R.string.scan_hint_title)).assertIsDisplayed()
        composeRule.onNodeWithTag(HomeTestTags.SCAN_HINT_OK).performClick()
        composeRule.waitForIdle()

        assertTrue(container.preferences.scanHintShown)
        composeRule.onAllNodesWithTag(HomeTestTags.SCAN_HINT).assertCountEquals(0)
        // Robolectric has no Google Play services, so the scanner cannot start: F3's dialog instead of a crash.
        composeRule.waitUntilExactlyOneExists(hasText(string(R.string.scan_unavailable_title)), timeoutMillis = 10_000)
        composeRule.onNodeWithText(string(R.string.scan_unavailable_message)).assertIsDisplayed()
        composeRule.onNodeWithTag(DialogTestTags.OK).performClick()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithText(string(R.string.scan_unavailable_title)).fetchSemanticsNodes().isEmpty()
        }

        // The hint is never shown again.
        composeRule.onNodeWithTag(HomeTestTags.SCAN_FAB).performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(HomeTestTags.SCAN_HINT).assertCountEquals(0)
    }

    @Test
    fun savedReceiptAppearsInTheList() {
        awaitHome()
        val pages = listOf(
            scannerOutputFile(composeRule.activity, "p0.jpg", jpegBytes()),
            scannerOutputFile(composeRule.activity, "p1.jpg", jpegBytes()),
        )
        runBlocking { container.receiptRepository.createReceipt(pages, ReceiptSource.SCAN) }

        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.RECEIPT_ROW), timeoutMillis = 10_000)
        composeRule.onNodeWithText("2 pages").assertIsDisplayed()
        composeRule.onAllNodesWithTag(HomeTestTags.EMPTY).assertCountEquals(0)
    }

    // --- Gallery import (step 3a) ---

    @Test
    fun importTwoPhotos_theQuestionSurvivesRecreation_andCombineSavesOneReceiptWithBothPages() {
        awaitHome()
        val app = composeRule.activity.application
        val firstBytes = pngBytes(width = 41)
        val secondBytes = jpegBytes(width = 42)
        val first = registerContentUri(app, "main/first", firstBytes)
        val second = registerContentUri(app, "main/second", secondBytes)

        // Import tap: the photo picker is started (images only, numbered in tap order).
        composeRule.onNodeWithTag(HomeTestTags.IMPORT).performClick()
        composeRule.waitForIdle()
        val started = shadowOf(composeRule.activity).nextStartedActivityForResult
        assertNotNull("The photo picker must be started", started)
        assertEquals("android.provider.action.PICK_IMAGES", started.intent.action)
        assertEquals("image/*", started.intent.type)
        assertTrue(started.intent.getBooleanExtra("android.provider.extra.PICK_IMAGES_IN_ORDER", false))

        // The picker returns two photos in ClipData, in tap order.
        val result = Intent().apply {
            clipData = ClipData.newRawUri(null, first).apply { addItem(ClipData.Item(second)) }
        }
        composeRule.runOnUiThread {
            shadowOf(composeRule.activity).receiveResult(started.intent, Activity.RESULT_OK, result)
        }
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.IMPORT_CHOICE), timeoutMillis = 10_000)
        composeRule.onNodeWithText("2 photos picked").assertIsDisplayed()

        // Rotation: the question is still there.
        composeRule.activityRule.scenario.recreate()
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.IMPORT_CHOICE), timeoutMillis = 10_000)
        composeRule.onNodeWithText("2 photos picked").assertIsDisplayed()

        composeRule.onNodeWithTag(HomeTestTags.IMPORT_COMBINE).performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.RECEIPT_ROW), timeoutMillis = 10_000)
        composeRule.onNodeWithText("2 pages").assertIsDisplayed()
        composeRule.onAllNodesWithTag(HomeTestTags.IMPORT_CHOICE).assertCountEquals(0)
        val row = runBlocking { container.receiptRepository.observeReceiptList().first() }.single()
        assertEquals(ReceiptSource.IMPORT, row.source)
        val pages = container.database.pagesOfReceipt(row.id)
        assertArrayEquals(firstBytes, container.receiptFiles.pageFile(row.uuid, pages[0].fileName).readBytes())
        assertArrayEquals(secondBytes, container.receiptFiles.pageFile(row.uuid, pages[1].fileName).readBytes())
    }

    @Test
    fun noPickerApp_showsTheNoPhotoPickerDialog_andAfterOkASecondTapTriesAgain() {
        awaitHome()
        // Strict like a real phone: an intent that no app resolves throws ActivityNotFoundException.
        shadowOf(composeRule.activity.application).checkActivities(true)
        val title = string(R.string.import_picker_unavailable_title)

        composeRule.onNodeWithTag(HomeTestTags.IMPORT).performClick()
        composeRule.waitUntilExactlyOneExists(hasText(title), timeoutMillis = 10_000)
        composeRule.onNodeWithText(string(R.string.import_picker_unavailable_message)).assertIsDisplayed()
        // A dialog, not a message that goes away on its own.
        composeRule.mainClock.advanceTimeBy(10_000)
        composeRule.onNodeWithText(title).assertIsDisplayed()
        composeRule.onNodeWithTag(DialogTestTags.OK).performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText(title).fetchSemanticsNodes().isEmpty()
        }

        // The guard was reset, so the next tap tries again (and fails the same way).
        composeRule.onNodeWithTag(HomeTestTags.IMPORT).performClick()
        composeRule.waitUntilExactlyOneExists(hasText(title), timeoutMillis = 10_000)
        assertTrue(runBlocking { container.receiptRepository.observeReceiptList().first() }.isEmpty())
    }

    // --- A safety copy that cannot be made (step 3c) ---

    /**
     * An app that finds a version-1 database at start (so the upgrade needs a safety copy) whose copy fails as
     * [backup] makes it fail, and that records the process-ending call instead of ending the test's process.
     */
    abstract class BackupFailingApp : ReceiptVaultApp() {
        var endProcessCalls = 0

        abstract fun backup(context: Context, name: String): DatabaseBackup

        override fun onCreate() {
            installV1Fixture(this, ReceiptDatabase.FILE_NAME)
            super.onCreate()
        }

        override fun createContainer(): AppContainer = AppContainer(
            this,
            buildDatabase = { c, name, hooks -> ReceiptDatabase.build(c, name, hooks, backup = backup(c, name)) },
        )

        override fun endProcess() {
            endProcessCalls++
        }
    }

    /** 14.2 MB short of the space the copy needs. */
    class NoSpaceApp : BackupFailingApp() {
        override fun backup(context: Context, name: String) = DatabaseBackup(
            context.getDatabasePath(name),
            File(context.filesDir, DatabaseBackup.BACKUPS_DIR),
            ReceiptDatabase.VERSION,
            usableSpace = { context.getDatabasePath(name).length() + DatabaseBackup.HEADROOM_BYTES - 14_200_000 },
        )
    }

    /** The copy throws an I/O error. */
    class CopyFailsApp : BackupFailingApp() {
        override fun backup(context: Context, name: String) = DatabaseBackup(
            context.getDatabasePath(name),
            File(context.filesDir, DatabaseBackup.BACKUPS_DIR),
            ReceiptDatabase.VERSION,
            copyFile = { _, _ -> throw IOException("forced copy failure") },
        )
    }

    private fun awaitBackupFailedScreen() {
        composeRule.waitUntilExactlyOneExists(hasTestTag(DatabaseBackupFailedTestTags.SCREEN), timeoutMillis = 10_000)
        assertEquals(DatabaseStatus.BACKUP_FAILED, container.databaseStatus.value)
        composeRule.onNodeWithText(string(R.string.database_backup_failed_title)).assertIsDisplayed()
        composeRule.onAllNodesWithTag(DatabaseErrorTestTags.SCREEN).assertCountEquals(0)
        composeRule.onAllNodesWithTag(HomeTestTags.SCAN_FAB).assertCountEquals(0)
    }

    @Test
    @Config(application = NoSpaceApp::class)
    fun aCopyWithoutEnoughSpace_showsTheBackupFailedScreenWithTheAmount_andSavesNoScanResult() {
        awaitBackupFailedScreen()
        composeRule.onNodeWithTag(DatabaseBackupFailedTestTags.NEXT_STEP)
            .assertTextEquals("Free 15 MB, then close and reopen the app.")

        // A scan result delivered now (to the activity's view model, as the scanner's launcher does) is not saved.
        val page = scannerOutputFile(composeRule.activity, "late_scan.jpg", jpegBytes())
        val homeViewModel = ViewModelProvider(composeRule.activity, HomeViewModel.factory(container))[HomeViewModel::class.java]
        composeRule.runOnUiThread { homeViewModel.onScanFinished(listOf(page)) }
        composeRule.waitForIdle()
        assertTrue("The scanner's output is kept", File(page.path!!).isFile)
        assertTrue(container.receiptFiles.receiptsRoot.list().orEmpty().isEmpty())
        assertEquals(1, readOnlyUserVersion(composeRule.activity.getDatabasePath(ReceiptDatabase.FILE_NAME)))
    }

    @Test
    @Config(application = NoSpaceApp::class)
    fun onTheBackupFailedScreen_backAlsoFinishesTheTaskAndEndsTheProcess() {
        awaitBackupFailedScreen()
        val app = composeRule.activity.application as NoSpaceApp

        Espresso.pressBackUnconditionally()
        composeRule.waitForIdle()

        assertTrue("The task is finished", composeRule.activity.isFinishing)
        assertEquals(1, app.endProcessCalls)
    }

    @Test
    @Config(application = CopyFailsApp::class)
    fun aCopyThatFails_showsTheCode_andCloseFinishesTheTaskAndEndsTheProcess() {
        awaitBackupFailedScreen()
        composeRule.onNodeWithTag(DatabaseBackupFailedTestTags.NEXT_STEP)
            .assertTextEquals("Close and reopen the app. If it keeps happening, report code copy-io.")
        val app = composeRule.activity.application as CopyFailsApp
        assertEquals(0, app.endProcessCalls)

        composeRule.onNodeWithTag(DatabaseBackupFailedTestTags.CLOSE).performClick()
        composeRule.waitForIdle()

        assertTrue("The task is finished", composeRule.activity.isFinishing)
        assertEquals(1, app.endProcessCalls)
        assertEquals(1, readOnlyUserVersion(composeRule.activity.getDatabasePath(ReceiptDatabase.FILE_NAME)))
    }
}
