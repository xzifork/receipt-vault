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
 * The export and import flows from the launchers' results (docs/plans/step-4-zip-export-restore.md, section 11;
 * docs/plans/step-4f-simplify.md, B1 and B2): the save screen's document starts an export; the open screen's document
 * starts the import at once; a refusal becomes the error result with nothing written; Cancel; Back (no document) does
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
        // A second tap while the save screen opens is ignored, and so is "Import".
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
    fun exportFailure_showsNotSaved_withItsCode() {
        vault.scan(jpegBytes())
        vault.docs.wrapOutput = { throw java.io.IOException("No space left on device") }
        val vm = viewModel()

        assertTrue(vm.onExportClick())
        vm.onExportDocumentCreated(vault.docs.uri("backup.zip"))

        assertEquals(BackupDialogState.ExportNotSaved("export-write"), vm.await<BackupDialogState.ExportNotSaved>())
        vm.onOk()
        assertNull(runBlocking { withTimeout(5_000) { vm.dialog.first { it == null } } })
    }

    @Test
    fun restoreDocument_startsTheImportAtOnce_andShowsItsSummary() {
        val kept = vault.scan(jpegBytes(width = 20))
        val gone = vault.scan(jpegBytes(width = 21))
        vault.export()
        clock.advance(Duration.ofMinutes(5))
        vault.note(kept, "Changed after the export")
        vault.deletePermanently(gone)
        val vm = viewModel()

        assertTrue(vm.onRestoreClick())
        vm.onRestoreDocumentPicked(vault.docs.uri("backup.zip"))

        // No question: picking the file is the confirmation.
        val done = vm.await<BackupDialogState.RestoreDone>()
        assertEquals(RestoreSummary(added = 1, present = 1), done.summary)
        assertEquals(listOf(kept, gone).sorted(), vault.listUuids().sorted())
        // Add-only: the receipt already on the phone keeps the note it has now.
        assertEquals("Changed after the export", vault.row(kept).note)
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
    fun cancelWhileTheImportReadsTheFile_closesTheSurface_andAddsNothing() {
        vault.scan(jpegBytes())
        vault.export()
        vault.wipe()
        val release = java.util.concurrent.CountDownLatch(1)
        vault.docs.wrapInput = { input ->
            release.await(20, java.util.concurrent.TimeUnit.SECONDS)
            input
        }
        val vm = viewModel()
        vm.onRestoreDocumentPicked(vault.docs.uri("backup.zip"))
        val running = vm.await<BackupDialogState.Progress>()
        assertTrue(running.restore)
        assertEquals(BackupPhase.CHECKING, running.phase)
        assertNull(running.fraction)

        vm.onCancel()
        assertTrue(vm.await<BackupDialogState.Progress>().cancelling)
        release.countDown()

        assertNull(runBlocking { withTimeout(20_000) { vm.dialog.first { it == null } } })
        assertTrue(vault.snapshot().isEmpty())
        assertTrue(vault.stagingIsEmpty())
    }

    @Test
    fun anImport_neitherAddsNorCountsExpiredTrashReceipts() {
        val present = vault.scan(jpegBytes(width = 30))
        val expired = vault.scan(jpegBytes(width = 31))
        vault.moveToTrash(expired)
        vault.export()
        vault.deletePermanently(expired)
        clock.advance(Duration.ofDays(31))
        val vm = viewModel()

        vm.onRestoreDocumentPicked(vault.docs.uri("backup.zip"))

        val done = vm.await<BackupDialogState.RestoreDone>()
        assertEquals(RestoreSummary(present = 1), done.summary)
        assertEquals(listOf(present), vault.listUuids())
        assertEquals(emptyList<String>(), vault.trashUuids())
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
