package com.receiptvault.app

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.DatabaseStatus
import com.receiptvault.app.data.ReceiptRepository
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.data.ReceiptWithPages
import com.receiptvault.app.data.TrashedRef
import com.receiptvault.app.testutil.DelegatingReceiptDao
import com.receiptvault.app.testutil.findReceiptByUuid
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.scannerOutputFile
import com.receiptvault.app.testutil.updateNote
import com.receiptvault.app.ui.AppContent
import com.receiptvault.app.ui.HomeKey
import com.receiptvault.app.ui.ReceiptDetailKey
import com.receiptvault.app.ui.TrashKey
import com.receiptvault.app.ui.TrashedReceiptKey
import com.receiptvault.app.ui.close
import com.receiptvault.app.ui.detail.EditorTab
import com.receiptvault.app.ui.detail.ReceiptDetailTestTags
import com.receiptvault.app.ui.detail.ReceiptDetailViewModel
import com.receiptvault.app.ui.error.DatabaseErrorTestTags
import com.receiptvault.app.ui.home.HomeTestTags
import com.receiptvault.app.ui.home.HomeViewModel
import com.receiptvault.app.ui.home.ImportLauncher
import com.receiptvault.app.ui.home.ScanLauncher
import com.receiptvault.app.ui.openTrash
import com.receiptvault.app.ui.openTrashedReceipt
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import com.receiptvault.app.ui.trash.TrashTestTags
import com.receiptvault.app.ui.trash.TrashViewModel
import java.time.Clock
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Process death: [StateRestorationTester] saves all saveable state, throws the composition away (which also clears
 * the receipt screen's view model) and composes again from the saved state. The restored composition first sees
 * the database still OPENING, as after a real process restart.
 *
 * Runs with a plain Application; the test builds its own container on its own database.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class NavigationRestorationTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val databaseName = "navigation_restoration_test.db"
    private lateinit var container: AppContainer

    /** Every subscription to the receipt screen's query. */
    private val detailQueries = AtomicInteger(0)
    private val failDetailQuery = AtomicBoolean(false)

    /** When set, a restore from the trash through [repository] waits for it. */
    @Volatile
    private var restoreGate: CountDownLatch? = null

    /** Compositions after a restore see OPENING until this is cleared, as while the database opens. */
    private var holdRestoredCompositionsOpening by mutableStateOf(true)
    private lateinit var backStack: NavBackStack<NavKey>

    @Before
    fun setUp() {
        context.deleteDatabase(databaseName)
        container = AppContainer(context, databaseName)
        runBlocking { withTimeout(10_000) { container.openDatabase()!!.join() } }
        assertEquals(DatabaseStatus.READY, container.databaseStatus.value)
    }

    @After
    fun tearDown() {
        container.appScope.cancel()
        container.database.close()
    }

    private val repository by lazy {
        val dao = object : DelegatingReceiptDao(container.database.receiptDao()) {
            override fun observeReceiptWithPages(id: Long): Flow<ReceiptWithPages?> = flow {
                detailQueries.incrementAndGet()
                if (failDetailQuery.get()) throw SQLiteException("forced receipt query failure")
                emitAll(real.observeReceiptWithPages(id))
            }

            override suspend fun restoreFromTrash(id: Long): Int {
                restoreGate?.await(10, TimeUnit.SECONDS)
                return real.restoreFromTrash(id)
            }
        }
        ReceiptRepository(
            dao = dao,
            files = container.receiptFiles,
            contentResolver = context.contentResolver,
            clock = Clock.systemUTC(),
            isDatabaseFailed = container::isDatabaseFailed,
        )
    }

    private fun saveReceipt(pages: Int): Long = runBlocking {
        val uris = (0 until pages).map { scannerOutputFile(context, "restore_$it.jpg", jpegBytes()) }
        val uuid = container.receiptRepository.createReceipt(uris, ReceiptSource.SCAN)
        container.database.findReceiptByUuid(uuid)!!.id
    }

    private lateinit var homeViewModel: HomeViewModel

    private fun setContent(tester: StateRestorationTester) {
        homeViewModel = HomeViewModel(
            repository = container.receiptRepository,
            receiptFiles = container.receiptFiles,
            preferences = container.preferences,
            saveScope = container.appScope,
            onListLoadFailed = container::markDatabaseFailed,
        )
        var compositions = 0
        tester.setContent {
            ReceiptVaultTheme {
                val generation = remember { ++compositions }
                val containerStatus by container.databaseStatus.collectAsState()
                val status = if (generation > 1 && holdRestoredCompositionsOpening) {
                    DatabaseStatus.OPENING
                } else {
                    containerStatus
                }
                // Created before the status check, exactly as AppContent's default does; kept here to inspect it.
                backStack = rememberNavBackStack(HomeKey)
                AppContent(
                    databaseStatus = status,
                    homeViewModel = homeViewModel,
                    scanLauncher = ScanLauncher {},
                    importLauncher = ImportLauncher {},
                    detailViewModelFactory = { id, mode ->
                        ReceiptDetailViewModel.factory(
                            receiptId = id,
                            mode = mode,
                            repository = repository,
                            receiptFiles = container.receiptFiles,
                            clock = container.clock,
                            writeScope = container.appScope,
                            onLoadFailed = container::markDatabaseFailed,
                            saveToGallery = container.gallerySaver::save,
                        )
                    },
                    trashViewModelFactory = {
                        TrashViewModel.factory(
                            repository = repository,
                            receiptFiles = container.receiptFiles,
                            clock = container.clock,
                            writeScope = container.appScope,
                            onLoadFailed = container::markDatabaseFailed,
                        )
                    },
                    backupFailure = null,
                    onCloseApp = {},
                    backStack = backStack,
                )
            }
        }
    }

    private fun moveToTrash(id: Long) = runBlocking { check(container.receiptRepository.moveToTrash(id)) }

    private fun deletePermanently(id: Long) = runBlocking {
        val repo = container.receiptRepository
        repo.moveToTrash(id)
        val deletedAt = repo.observeTrash().first().single { it.id == id }.deletedAt!!
        check(repo.deletePermanently(listOf(TrashedRef(id, deletedAt))).deleted == 1)
    }

    /** Process death: the ViewModelStore does not survive, so state must come from saved state. */
    private fun processDeath(tester: StateRestorationTester) {
        composeRule.runOnUiThread { composeRule.activity.viewModelStore.clear() }
        tester.emulateSavedInstanceStateRestore()
    }

    /** Opens the trash and the receipt [id] in it, through the back stack the screens use. */
    private fun openTheTrashedReceipt(id: Long) {
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.SCAN_FAB), timeoutMillis = 10_000)
        composeRule.runOnUiThread {
            backStack.openTrash()
            backStack.openTrashedReceipt(id)
        }
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.TRASH_BANNER), timeoutMillis = 10_000)
    }

    private fun openTheReceipt() {
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.RECEIPT_ROW), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(HomeTestTags.RECEIPT_ROW).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.SCREEN), timeoutMillis = 10_000)
    }

    /** While OPENING, no screen exists at all. */
    private fun assertNoScreen() {
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SCREEN).assertCountEquals(0)
        composeRule.onAllNodesWithTag(HomeTestTags.SCAN_FAB).assertCountEquals(0)
        composeRule.onAllNodesWithTag(DatabaseErrorTestTags.SCREEN).assertCountEquals(0)
    }

    @Test
    fun restoredWhileOpening_popsNothingAndQueriesNothing_thenShowsTheReceiptWithItsNoteDraft() {
        val id = saveReceipt(pages = 2)
        val tester = StateRestorationTester(composeRule)
        setContent(tester)
        openTheReceipt()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.EDITOR), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.editorTab(EditorTab.NOTE)).performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_FIELD).performTextInput("Draft before process death")
        composeRule.waitForIdle()

        // Process death: the ViewModelStore does not survive, so state must come from saved state.
        composeRule.runOnUiThread { composeRule.activity.viewModelStore.clear() }
        tester.emulateSavedInstanceStateRestore()

        assertNoScreen()
        val queriesWhileOpening = detailQueries.get()
        assertEquals(listOf(HomeKey, ReceiptDetailKey(id)), backStack.toList())
        // Give a stray query every chance to run.
        Thread.sleep(200)
        composeRule.waitForIdle()
        assertEquals("No receipt query may run while the database opens", queriesWhileOpening, detailQueries.get())

        holdRestoredCompositionsOpening = false

        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.EDITOR), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_FIELD).assert(hasText("Draft before process death"))
        assertEquals(listOf(HomeKey, ReceiptDetailKey(id)), backStack.toList())
        assertTrue(detailQueries.get() > queriesWhileOpening)
    }

    /** The editor, its draft and "Discard changes?" survive. */
    @Test
    fun restoredWithTheEditorAndDiscardChangesShowing_bringsBackAll_andKeepEditingKeepsTheDraft() {
        val id = saveReceipt(pages = 1)
        runBlocking { container.receiptRepository.updateNote(id, "Stored note") }
        val tester = StateRestorationTester(composeRule)
        setContent(tester)
        openTheReceipt()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.EDITOR), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.editorTab(EditorTab.NOTE)).performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_FIELD).performTextReplacement("Stored note, changed")
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_CANCEL).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.DISCARD_DIALOG), timeoutMillis = 10_000)

        processDeath(tester)
        assertNoScreen()
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.DISCARD_DIALOG).assertCountEquals(0)
        holdRestoredCompositionsOpening = false

        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.DISCARD_DIALOG), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDITOR).assertExists()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_FIELD).assert(hasText("Stored note, changed"))
        assertEquals(listOf(HomeKey, ReceiptDetailKey(id)), backStack.toList())

        composeRule.onNodeWithTag(ReceiptDetailTestTags.DISCARD_KEEP).performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.DISCARD_DIALOG).assertCountEquals(0)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_FIELD).assert(hasText("Stored note, changed"))
        // The original survived too: ✕ still asks, because the text differs from the note when the editor opened.
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_CANCEL).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.DISCARD_DIALOG), timeoutMillis = 10_000)
        assertEquals("Stored note", container.database.findReceiptByUuid(uuidOf(id))!!.note)
    }

    /** The info strip's remembered flag is AppContent's saveable state, so a restored process keeps it. */
    @Test
    fun restoredWithTheStripExpanded_showsItExpanded_onTheSamePage() {
        saveReceipt(pages = 2)
        val tester = StateRestorationTester(composeRule)
        setContent(tester)
        openTheReceipt()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGER).performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.INFO_STRIP).performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()

        processDeath(tester)
        holdRestoredCompositionsOpening = false

        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.INFO_STRIP), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.INFO_STRIP).assert(
            SemanticsMatcher("expanded") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Show less" },
        )
    }

    private fun uuidOf(id: Long): String = runBlocking {
        container.receiptRepository.observeReceiptList().first().single { it.id == id }.uuid
    }

    @Test
    fun restoredWithAReceiptThatNoLongerExists_popsToTheListOnlyAfterReadyAndRoomsAnswer() {
        val id = saveReceipt(pages = 1)
        val tester = StateRestorationTester(composeRule)
        setContent(tester)
        openTheReceipt()

        // Process death: the ViewModelStore does not survive, so state must come from saved state.
        composeRule.runOnUiThread { composeRule.activity.viewModelStore.clear() }
        tester.emulateSavedInstanceStateRestore()
        // The row disappears while the database is still opening (for example, deleted before the process died).
        deletePermanently(id)

        assertNoScreen()
        val queriesWhileOpening = detailQueries.get()
        assertEquals(listOf(HomeKey, ReceiptDetailKey(id)), backStack.toList())

        holdRestoredCompositionsOpening = false

        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.EMPTY), timeoutMillis = 10_000)
        assertEquals(listOf<NavKey>(HomeKey), backStack.toList())
        assertTrue("The pop follows Room's answer", detailQueries.get() > queriesWhileOpening)
    }

    @Test
    fun restoredWithAFailingReceiptQuery_showsTheErrorScreen_andPopsNothing() {
        val id = saveReceipt(pages = 1)
        val tester = StateRestorationTester(composeRule)
        setContent(tester)
        openTheReceipt()

        // Process death: the ViewModelStore does not survive, so state must come from saved state.
        composeRule.runOnUiThread { composeRule.activity.viewModelStore.clear() }
        tester.emulateSavedInstanceStateRestore()
        failDetailQuery.set(true)
        assertNoScreen()

        holdRestoredCompositionsOpening = false

        composeRule.waitUntilExactlyOneExists(hasTestTag(DatabaseErrorTestTags.SCREEN), timeoutMillis = 10_000)
        assertEquals(DatabaseStatus.FAILED, container.databaseStatus.value)
        assertEquals(listOf(HomeKey, ReceiptDetailKey(id)), backStack.toList())
        composeRule.onAllNodesWithTag(HomeTestTags.SCAN_FAB).assertCountEquals(0)
    }

    // --- The trash ---

    /** A receipt in the trash, opened from the trash with its delete-permanently question open, then process death. */
    private fun restoredTrashedReceiptWithItsQuestion(): Pair<StateRestorationTester, Long> {
        val id = saveReceipt(pages = 1)
        moveToTrash(id)
        val tester = StateRestorationTester(composeRule)
        setContent(tester)
        openTheTrashedReceipt(id)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DELETE_PERMANENTLY).performClick()
        composeRule.waitUntilExactlyOneExists(
            hasTestTag(ReceiptDetailTestTags.DELETE_PERMANENTLY_DIALOG),
            timeoutMillis = 10_000,
        )
        processDeath(tester)
        return tester to id
    }

    @Test
    fun restoredTrashedReceiptWhileOpening_popsNothingAndQueriesNothing_thenShowsItWithItsOpenQuestion() {
        val (_, id) = restoredTrashedReceiptWithItsQuestion()

        assertNoScreen()
        val queriesWhileOpening = detailQueries.get()
        assertEquals(listOf(HomeKey, TrashKey, TrashedReceiptKey(id)), backStack.toList())
        Thread.sleep(200)
        composeRule.waitForIdle()
        assertEquals("No receipt query may run while the database opens", queriesWhileOpening, detailQueries.get())

        holdRestoredCompositionsOpening = false

        composeRule.waitUntilExactlyOneExists(
            hasTestTag(ReceiptDetailTestTags.DELETE_PERMANENTLY_DIALOG),
            timeoutMillis = 10_000,
        )
        composeRule.onNodeWithTag(ReceiptDetailTestTags.TRASH_BANNER).assertExists()
        assertEquals(listOf(HomeKey, TrashKey, TrashedReceiptKey(id)), backStack.toList())
    }

    @Test
    fun restoredTrashedReceiptThatWasPurgedMeanwhile_popsToTheTrashOnlyAfterReady() {
        val (_, id) = restoredTrashedReceiptWithItsQuestion()
        // Deleted permanently while the database opens (for example by the 30-day rule at start-up).
        runBlocking {
            val deletedAt = container.receiptRepository.observeTrash().first().single().deletedAt!!
            container.receiptRepository.deletePermanently(listOf(TrashedRef(id, deletedAt)))
        }

        assertNoScreen()
        assertEquals(listOf(HomeKey, TrashKey, TrashedReceiptKey(id)), backStack.toList())

        holdRestoredCompositionsOpening = false

        composeRule.waitUntilExactlyOneExists(hasTestTag(TrashTestTags.EMPTY_STATE), timeoutMillis = 10_000)
        assertEquals(listOf(HomeKey, TrashKey), backStack.toList())
        composeRule.onAllNodesWithText(context.getString(R.string.receipt_restored)).assertCountEquals(0)
    }

    @Test
    fun restoredTrashedReceiptThatWasRestoredMeanwhile_popsToTheTrash_whichSaysReceiptRestored() {
        val (_, id) = restoredTrashedReceiptWithItsQuestion()
        runBlocking { container.receiptRepository.restoreFromTrash(id) }

        assertNoScreen()
        assertEquals(listOf(HomeKey, TrashKey, TrashedReceiptKey(id)), backStack.toList())

        holdRestoredCompositionsOpening = false

        composeRule.waitUntilExactlyOneExists(hasText(context.getString(R.string.receipt_restored)), timeoutMillis = 10_000)
        assertEquals(listOf(HomeKey, TrashKey), backStack.toList())
        composeRule.onNodeWithTag(TrashTestTags.SCREEN).assertExists()
    }

    /** The receipt opened from the list, with its move-to-trash question open, then process death. */
    private fun restoredReceiptWithTheMoveToTrashQuestion(): Long {
        val id = saveReceipt(pages = 1)
        val tester = StateRestorationTester(composeRule)
        setContent(tester)
        openTheReceipt()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.MOVE_TO_TRASH_DIALOG), timeoutMillis = 10_000)
        processDeath(tester)
        return id
    }

    @Test
    fun restoredReceiptWithTheMoveToTrashQuestionOpen_showsItAgainAfterReady() {
        val id = restoredReceiptWithTheMoveToTrashQuestion()

        assertNoScreen()
        holdRestoredCompositionsOpening = false

        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.MOVE_TO_TRASH_DIALOG), timeoutMillis = 10_000)
        assertEquals(listOf(HomeKey, ReceiptDetailKey(id)), backStack.toList())
    }

    @Test
    fun restoredReceiptThatIsNowInTheTrash_popsToTheList_whichSaysMovedToTrash() {
        val id = restoredReceiptWithTheMoveToTrashQuestion()
        // The move was confirmed just before the process died, and committed.
        moveToTrash(id)

        assertNoScreen()
        assertEquals(listOf(HomeKey, ReceiptDetailKey(id)), backStack.toList())
        holdRestoredCompositionsOpening = false

        composeRule.waitUntilExactlyOneExists(hasText(context.getString(R.string.moved_to_trash)), timeoutMillis = 10_000)
        assertEquals(listOf<NavKey>(HomeKey), backStack.toList())
        composeRule.onNodeWithTag(HomeTestTags.EMPTY).assertExists()
    }

    // --- A restore from the trash marks the receipt "New" ---

    @Test
    fun aTrashRowsRestoreWhoseResultArrivesAfterLeavingTheTrash_stillMarksTheReceipt() {
        val id = saveReceipt(pages = 1)
        moveToTrash(id)
        val uuid = runBlocking { container.receiptRepository.observeTrash().first() }.single().uuid
        restoreGate = CountDownLatch(1)
        setContent(StateRestorationTester(composeRule))
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.SCAN_FAB), timeoutMillis = 10_000)
        composeRule.runOnUiThread { backStack.openTrash() }
        composeRule.waitUntilExactlyOneExists(hasTestTag(TrashTestTags.RESTORE), timeoutMillis = 10_000)

        composeRule.onNodeWithTag(TrashTestTags.RESTORE).performClick()
        // Back to the list while the restore is still running; the trash's view model is cleared.
        composeRule.runOnUiThread { backStack.close(TrashKey) }
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.EMPTY), timeoutMillis = 10_000)
        assertEquals(listOf<NavKey>(HomeKey), backStack.toList())

        restoreGate!!.countDown()

        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.RECEIPT_ROW), timeoutMillis = 10_000)
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_NEW, useUnmergedTree = true).fetchSemanticsNodes().size == 1
        }
        assertEquals(listOf(uuid), homeViewModel.uiState.value.receipts.orEmpty().filter { it.isNew }.map { it.uuid })
    }

    @Test
    fun aReceiptRestoredWhileItsTrashedScreenWasRestoredFromProcessDeath_isMarkedInTheList() {
        val (_, id) = restoredTrashedReceiptWithItsQuestion()
        runBlocking { container.receiptRepository.restoreFromTrash(id) }
        holdRestoredCompositionsOpening = false

        composeRule.waitUntilExactlyOneExists(hasText(context.getString(R.string.receipt_restored)), timeoutMillis = 10_000)
        composeRule.runOnUiThread { backStack.close(TrashKey) }

        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_NEW, useUnmergedTree = true).fetchSemanticsNodes().size == 1
        }
    }
}
