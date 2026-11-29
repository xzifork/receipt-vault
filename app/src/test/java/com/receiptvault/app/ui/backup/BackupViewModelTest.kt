package com.receiptvault.app.ui.backup

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.archive.ArchiveJobs
import com.receiptvault.app.data.archive.RestoreRefusal
import com.receiptvault.app.data.archive.RestoreSummary
import com.receiptvault.app.testutil.ArchiveTestVault
import com.receiptvault.app.testutil.MutableClock
import com.receiptvault.app.testutil.jpegBytes
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The backup flows from the launchers' results (docs/plans/step-4-zip-export-restore.md, section 11): the save screen's
 * document starts an export; the open screen's document starts the pre-check, whose preview becomes the question; a
 * refusal becomes the error dialog with nothing written; Restore and Cancel; launch failures become messages; Back (no
 * document) does nothing.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class BackupViewModelTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val clock = MutableClock(Instant.parse("2026-12-02T13:03:00Z"), ZoneId.of("Europe/Paris"))
    private val vault = ArchiveTestVault(context, clock)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var free = 3_400_000_000L

    @Before
    fun setUp() {
        // viewModelScope runs on Main: unconfined here, so the dialog state follows the jobs without a looper.
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        scope.cancel()
        vault.close()
        Dispatchers.resetMain()
    }

    private fun viewModel(): BackupViewModel {
        vault.usableSpace = { free }
        return BackupViewModel(
            jobs = ArchiveJobs(scope, vault.exporter(), vault.restorer()),
            clock = clock,
            formatSize = { "$it B" },
            formatDateTime = { "at $it" },
        )
    }

    private inline fun <reified T : BackupDialogState> BackupViewModel.await(): T =
        runBlocking { withTimeout(20_000) { dialog.first { it is T } } } as T

    @Test
    fun theSuggestedFileName_isTheLocalDateAndTime() {
        assertEquals("2026-12-02-1403", viewModel().exportTimestamp())
    }

    @Test
    fun exportDocument_startsTheExport_andItsResultStaysUntilOk() {
        vault.scan(jpegBytes())
        val vm = viewModel()
        assertNull(vm.dialog.value)

        assertTrue(vm.onExportClick())
        // A second tap while the save screen opens is ignored, and so is "Restore".
        assertFalse(vm.onExportClick())
        assertFalse(vm.onRestoreClick())
        vm.onExportDocumentCreated(vault.docs.uri("backup.zip"))

        val saved = vm.await<BackupDialogState.ExportSaved>()
        assertEquals(1, saved.receipts)
        assertEquals("${vault.docs.file(vault.docs.uri("backup.zip")).length()} B", saved.size)
        vm.onOk()
        assertNull(runBlocking { withTimeout(5_000) { vm.dialog.first { it == null } } })
        assertTrue(vm.onExportClick())
    }

    @Test
    fun backOnTheSaveOrOpenScreen_doesNothing() {
        val vm = viewModel()
        assertTrue(vm.onExportClick())
        vm.onExportDocumentCreated(null)
        assertNull(vm.dialog.value)
        assertTrue(vm.onRestoreClick())
        vm.onRestoreDocumentPicked(null)
        assertNull(vm.dialog.value)
        assertEquals(0, vault.docs.outputOpens + vault.docs.inputOpens)
        // Both work again.
        assertTrue(vm.onExportClick())
    }

    @Test
    fun restoreDocument_showsTheQuestionWithItsPreview_thenRestoreShowsTheSummary() {
        val kept = vault.scan(jpegBytes(width = 20))
        val gone = vault.scan(jpegBytes(width = 21))
        vault.export()
        clock.advance(Duration.ofMinutes(5))
        vault.note(kept, "Changed after the backup")
        vault.deletePermanently(gone)
        val vm = viewModel()

        assertTrue(vm.onRestoreClick())
        vm.onRestoreDocumentPicked(vault.docs.uri("backup.zip"))

        val question = vm.await<BackupDialogState.RestoreQuestion>()
        assertEquals("at ${Instant.parse("2026-12-02T13:03:00Z").toEpochMilli()}", question.backupDate)
        assertEquals(2, question.receiptCount)
        assertEquals(1, question.toAdd)
        assertEquals(1, question.differing)
        assertEquals("${jpegBytes(width = 21).size} B", question.needed)
        assertEquals("$free B", question.free)

        vm.onConfirmRestore()

        val done = vm.await<BackupDialogState.RestoreDone>()
        assertEquals(
            RestoreSummary(RestoreSummary.Outcome.FINISHED, added = 1, present = 1, differing = 1, planned = 1),
            done.summary,
        )
    }

    @Test
    fun cancelOnTheQuestion_closesIt_andNothingIsWritten() {
        vault.scan(jpegBytes())
        vault.export()
        vault.wipe()
        val vm = viewModel()
        vm.onRestoreDocumentPicked(vault.docs.uri("backup.zip"))
        vm.await<BackupDialogState.RestoreQuestion>()

        vm.onDismissQuestion()

        assertNull(vm.dialog.value)
        assertTrue(vault.snapshot().isEmpty())
    }

    @Test
    fun aRefusal_showsTheErrorDialog_andNothingIsWritten() {
        val vm = viewModel()
        val rows = vault.snapshot()

        vm.onRestoreDocumentPicked(vault.document("notes.zip", "not a zip".toByteArray()))

        val error = vm.await<BackupDialogState.RestoreError>()
        assertEquals(RestoreRefusal.NOT_BACKUP, error.reason)
        assertNull(error.amountToFree)
        assertEquals(rows, vault.snapshot())
        assertTrue(vault.stagingIsEmpty())
        vm.onOk()
        assertNull(runBlocking { withTimeout(5_000) { vm.dialog.first { it == null } } })
    }

    @Test
    fun notEnoughSpace_showsTheAmountToFree() {
        vault.scan(jpegBytes())
        vault.export()
        vault.wipe()
        free = 1_000
        val vm = viewModel()

        vm.onRestoreDocumentPicked(vault.docs.uri("backup.zip"))

        val error = vm.await<BackupDialogState.RestoreError>()
        assertEquals(RestoreRefusal.NO_SPACE, error.reason)
        assertEquals("${100_000_000L + jpegBytes().size - 1_000} B", error.amountToFree)
    }

    @Test
    fun cancelWhileReading_closesTheDialog() {
        vault.scan(jpegBytes())
        vault.export()
        val release = java.util.concurrent.CountDownLatch(1)
        vault.docs.wrapInput = { input ->
            release.await(20, java.util.concurrent.TimeUnit.SECONDS)
            input
        }
        val vm = viewModel()
        vm.onRestoreDocumentPicked(vault.docs.uri("backup.zip"))
        val reading = vm.await<BackupDialogState.Progress>()
        assertEquals(BackupPhase.READING_BACKUP, reading.phase)
        assertNull(reading.fraction)

        vm.onCancel()

        assertNull(runBlocking { withTimeout(5_000) { vm.dialog.first { it == null } } })
        release.countDown()
    }

    @Test
    fun launchFailures_becomeMessages_andTheMenuWorksAgain() {
        val vm = viewModel()
        assertTrue(vm.onExportClick())
        vm.onExportPickerUnavailable()
        assertTrue(vm.onRestoreClick())
        vm.onRestorePickerUnavailable()

        val messages = runBlocking { withTimeout(5_000) { listOf(vm.messages.first(), vm.messages.first()) } }

        assertEquals(listOf(BackupMessage.EXPORT_PICKER_UNAVAILABLE, BackupMessage.RESTORE_PICKER_UNAVAILABLE), messages)
        assertTrue(vm.onExportClick())
    }
}
