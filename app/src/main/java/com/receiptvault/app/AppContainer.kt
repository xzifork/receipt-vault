package com.receiptvault.app

import android.content.Context
import android.util.Log
import com.receiptvault.app.data.AppPreferences
import com.receiptvault.app.data.DatabaseStatus
import com.receiptvault.app.data.ReceiptDatabase
import com.receiptvault.app.data.ReceiptFiles
import com.receiptvault.app.data.ReceiptRepository
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Manual dependency injection container: the long-lived objects (database, repository, file storage).
 * ViewModels get their dependencies from it through ViewModelProvider.Factory.
 *
 * Creating the container wipes filesDir/staging/ synchronously, before any save can start. Nothing else is
 * wiped at startup: not receipts/ and not the scanner's output in cacheDir, which may hold a scan whose result is
 * delivered after a process restart.
 */
class AppContainer(
    context: Context,
    databaseName: String = ReceiptDatabase.FILE_NAME,
    clock: Clock = SystemClockInCurrentZone,
) {
    private val appContext: Context = context.applicationContext

    /** Application-scoped work that must outlive screens, such as saving a receipt. */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val receiptFiles: ReceiptFiles = ReceiptFiles(appContext.filesDir, appContext.cacheDir).also { it.wipeStaging() }

    private val openStarted = AtomicBoolean(false)
    private val _databaseStatus = MutableStateFlow(DatabaseStatus.OPENING)

    /** Whether the database opened; the UI reads the database only once this is [DatabaseStatus.READY]. */
    val databaseStatus: StateFlow<DatabaseStatus> = _databaseStatus.asStateFlow()

    /**
     * When SQLite reports corruption, while opening or in any later query, the status becomes
     * [DatabaseStatus.FAILED] for the rest of the session, so the database-error screen is shown. The file is
     * never deleted, recreated or modified (see [ReceiptDatabase.build]).
     */
    val database: ReceiptDatabase = ReceiptDatabase.build(appContext, databaseName) { markDatabaseFailed() }

    val receiptRepository: ReceiptRepository = ReceiptRepository(
        dao = database.receiptDao(),
        files = receiptFiles,
        contentResolver = appContext.contentResolver,
        clock = clock,
        isDatabaseFailed = ::isDatabaseFailed,
    )

    val preferences: AppPreferences = AppPreferences(appContext)

    /**
     * Opens (and, on first start, creates) the database in the background. A failure only sets
     * [DatabaseStatus.FAILED]; the database file is left exactly as it is. Calling this again does nothing.
     */
    fun openDatabase() {
        if (!openStarted.compareAndSet(false, true)) return
        appScope.launch {
            val opened = try {
                database.openHelper.writableDatabase
                true
            } catch (e: Exception) {
                Log.e(TAG, "Database open failed; showing the database-error screen", e)
                false
            }
            // Only from OPENING: a corruption report during the open has already set FAILED, which must stay.
            _databaseStatus.compareAndSet(
                DatabaseStatus.OPENING,
                if (opened) DatabaseStatus.READY else DatabaseStatus.FAILED,
            )
        }
    }

    /**
     * The single source of truth for "the database is unusable": true once the status is [DatabaseStatus.FAILED].
     * Every write path checks it; nothing is written to the database for the rest of the session.
     */
    fun isDatabaseFailed(): Boolean = _databaseStatus.value == DatabaseStatus.FAILED

    /**
     * Sets [DatabaseStatus.FAILED] for the rest of the session (it is never cleared), so the database-error
     * screen is shown and every save is refused. Called on corruption, and when the home list query fails after
     * the database opened. The database file is left exactly as it is.
     */
    fun markDatabaseFailed() {
        _databaseStatus.value = DatabaseStatus.FAILED
    }

    private companion object {
        const val TAG = "AppContainer"
    }
}

/**
 * The system clock in the phone's current time zone, read on every call, so a time-zone change while the app
 * runs is reflected in the stored UTC offset of the next capture.
 */
private object SystemClockInCurrentZone : Clock() {
    override fun getZone(): ZoneId = ZoneId.systemDefault()
    override fun withZone(zone: ZoneId): Clock = system(zone)
    override fun instant(): Instant = Instant.now()
}
