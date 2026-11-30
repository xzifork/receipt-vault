package com.receiptvault.app.ui.backup

import android.app.Application
import android.content.Context
import androidx.lifecycle.SavedStateHandle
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
 * document starts an export; the open screen's document starts the pre-check, whose preview becomes the question with
 * F4's counts; a refusal becomes the error result with nothing written; Restore and Cancel; Back (no document) does
 * nothing. F3 (docs/plans/step-4b-ui-polish.md, section 3): a save or open screen that cannot be shown becomes a
 * blocking problem in saved state (a dialog with OK, no message), which OK clears and a recreated view model keeps.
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

    private fun viewModel(
        savedStateHandle: SavedStateHandle = SavedStateHandle(),
        jobs: ArchiveJobs = ArchiveJobs(scope, vault.exporter(), vault.restorer()),
    ): BackupViewModel {
        vault.usableSpace = { free }
        return BackupViewModel(
            jobs = jobs,
            clock = clock,
            formatSize = { "$it B" },
            formatDateTime = { "at $it" },
            savedStateHandle = savedStateHandle,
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
        // F4: the receipt on the phone (whose note changed) and none expired; together they make the backup's 2.
        assertEquals(1, question.present)
        assertEquals(1, question.differing)
        assertEquals(0, question.expired)
        assertEquals(question.receiptCount, question.toAdd + question.present + question.expired)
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
    fun theQuestion_countsExpiredReceipts_andNeedsNoSpace_whenNothingIsToBeAdded() {
        val present = vault.scan(jpegBytes(width = 30))
        val expired = vault.scan(jpegBytes(width = 31))
        vault.moveToTrash(expired)
        vault.export()
        vault.deletePermanently(expired)
        clock.advance(Duration.ofDays(31))
        val vm = viewModel()

        vm.onRestoreDocumentPicked(vault.docs.uri("backup.zip"))

        val question = vm.await<BackupDialogState.RestoreQuestion>()
        assertEquals(2, question.receiptCount)
        assertEquals(0, question.toAdd)
        assertEquals(1, question.present)
        assertEquals(0, question.differing)
        assertEquals(1, question.expired)
        assertNull(question.needed)
        assertEquals(listOf(present), vault.listUuids())
    }

    @Test
    fun noSaveOrOpenScreen_becomesABlockingProblem_okClearsIt_andThePanelWorksAgain() {
        val vm = viewModel()
        assertNull(vm.blockingProblem.value)

        assertTrue(vm.onExportClick())
        vm.onExportPickerUnavailable()
        assertEquals(BackupBlockingProblem.SAVE_PICKER_UNAVAILABLE, vm.blockingProblem.value)
        // No job, no surface: only the dialog.
        assertNull(vm.dialog.value)
        vm.onBlockingProblemAcknowledged()
        assertNull(vm.blockingProblem.value)

        assertTrue(vm.onRestoreClick())
        vm.onRestorePickerUnavailable()
        assertEquals(BackupBlockingProblem.OPEN_PICKER_UNAVAILABLE, vm.blockingProblem.value)
        vm.onBlockingProblemAcknowledged()
        assertNull(vm.blockingProblem.value)

        assertTrue(vm.onExportClick())
        assertEquals(0, vault.docs.outputOpens + vault.docs.inputOpens)
    }

    @Test
    fun aBlockingProblem_survivesRecreation_fromSavedState() {
        val handle = SavedStateHandle()
        val jobs = ArchiveJobs(scope, vault.exporter(), vault.restorer())
        val first = viewModel(handle, jobs)
        assertTrue(first.onExportClick())
        first.onExportPickerUnavailable()

        // A new view model on the same saved state (rotation, or a process restored from the background).
        val second = viewModel(handle, jobs)
        assertEquals(BackupBlockingProblem.SAVE_PICKER_UNAVAILABLE, second.blockingProblem.value)
        second.onBlockingProblemAcknowledged()
        assertNull(viewModel(handle, jobs).blockingProblem.value)

        second.onRestorePickerUnavailable()
        assertEquals(BackupBlockingProblem.OPEN_PICKER_UNAVAILABLE, viewModel(handle, jobs).blockingProblem.value)
        assertEquals(BackupBlockingProblem.OPEN_PICKER_UNAVAILABLE.name, handle.get<String>(BackupViewModel.KEY_BLOCKING_PROBLEM))
    }
}
