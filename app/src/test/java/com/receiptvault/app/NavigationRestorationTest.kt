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
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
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
import com.receiptvault.app.testutil.DelegatingReceiptDao
import com.receiptvault.app.testutil.findReceiptByUuid
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.scannerOutputFile
import com.receiptvault.app.ui.AppContent
import com.receiptvault.app.ui.HomeKey
import com.receiptvault.app.ui.ReceiptDetailKey
import com.receiptvault.app.ui.detail.ReceiptDetailTestTags
import com.receiptvault.app.ui.detail.ReceiptDetailViewModel
import com.receiptvault.app.ui.error.DatabaseErrorTestTags
import com.receiptvault.app.ui.home.HomeTestTags
import com.receiptvault.app.ui.home.HomeViewModel
import com.receiptvault.app.ui.home.ImportLauncher
import com.receiptvault.app.ui.home.ScanLauncher
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import java.time.Clock
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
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

    private fun setContent(tester: StateRestorationTester) {
        val homeViewModel = HomeViewModel(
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
                    detailViewModelFactory = { id ->
                        ReceiptDetailViewModel.factory(
                            receiptId = id,
                            repository = repository,
                            receiptFiles = container.receiptFiles,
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
    fun restoredWhileOpening_popsNothingAndQueriesNothing_thenShowsTheReceiptWithItsPageAndNoteDraft() {
        val id = saveReceipt(pages = 2)
        val tester = StateRestorationTester(composeRule)
        setContent(tester)
        openTheReceipt()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGER).performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_NOTE).performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_FIELD).performTextInput("Draft before process death")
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

        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.NOTE_DIALOG), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_FIELD).assert(hasText("Draft before process death"))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGE_LABEL).assertTextEquals("Page 2 of 2")
        assertEquals(listOf(HomeKey, ReceiptDetailKey(id)), backStack.toList())
        assertTrue(detailQueries.get() > queriesWhileOpening)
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
        runBlocking { container.receiptRepository.deleteReceipt(id) }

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
}
