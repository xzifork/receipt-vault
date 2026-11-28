package com.receiptvault.app.data

import android.app.Application
import android.content.Context
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.AppContainer
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.pngBytes
import com.receiptvault.app.testutil.registerContentUri
import com.receiptvault.app.testutil.scannerOutputFile
import com.receiptvault.app.testutil.withExif
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * TEMPORARY (step 3c, docs/plans/step-3c-trash.md, section 10): generates the committed schema-version-1 fixture
 * app/src/test/resources/databases/v1-from-main.db through the real version-1 code path (AppContainer and
 * ReceiptRepository as on main after step 3a), with a fixed clock and synthetic content only.
 *
 * It runs only while the fixture does not exist yet, prints the values the migration test expects, and is removed
 * in the commit that bumps the schema to version 2 (it cannot run on version-2 code).
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class V1FixtureGenerator {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** Unit tests run with the module directory (app/) as the working directory. */
    private val target = File("src/test/resources/databases/v1-from-main.db")

    /** A fixed clock that the generator moves forward between receipts. */
    private class SteppingClock(var now: Instant, private val zone: ZoneId) : Clock() {
        override fun getZone(): ZoneId = zone
        override fun withZone(zone: ZoneId): Clock = SteppingClock(now, zone)
        override fun instant(): Instant = now
    }

    @Test
    fun generateTheVersion1Fixture() {
        assumeFalse("The fixture already exists; delete it to regenerate", target.exists())
        val name = "v1-fixture-generator.db"
        context.deleteDatabase(name)
        val clock = SteppingClock(Instant.parse("2026-11-20T08:15:00Z"), ZoneId.of("Europe/Berlin"))
        val container = AppContainer(context, name, clock)
        runBlocking { withTimeout(10_000) { container.openDatabase()!!.join() } }
        check(container.databaseStatus.value == DatabaseStatus.READY)
        val repository = container.receiptRepository
        var counter = 0

        fun scan(pages: Int): String = runBlocking {
            val uris = (0 until pages).map { scannerOutputFile(context, "fixture_${counter++}.jpg", jpegBytes()) }
            repository.createReceipt(uris, ReceiptSource.SCAN)
        }

        fun import(vararg pages: ByteArray): String = runBlocking {
            val uris = pages.map { registerContentUri(context, "fixture/${counter++}", it) }
            repository.createReceipt(uris, ReceiptSource.IMPORT)
        }

        fun idOf(uuid: String): Long = container.database.openHelper.readableDatabase
            .query("SELECT id FROM receipts WHERE uuid = ?", arrayOf(uuid)).use { it.moveToFirst(); it.getLong(0) }

        fun step(hours: Long) {
            clock.now = clock.now.plus(Duration.ofHours(hours)).plusMillis(137)
        }

        // id 1: a one-page scan with a note that has line breaks and non-ASCII text.
        val first = scan(pages = 1)
        runBlocking { repository.updateNote(idOf(first), "Team lunch\nCafé Ünal — 2× espresso\n\nReceipt №17") }
        step(hours = 5)
        // id 2: an import of two photos taken in UTC-5 (captured_at != added_at, negative offset), no note.
        val photo = withExif(
            jpegBytes(),
            "jpg",
            mapOf(
                ExifInterface.TAG_DATETIME_ORIGINAL to "2026:11:02 18:22:05",
                ExifInterface.TAG_OFFSET_TIME_ORIGINAL to "-05:00",
            ),
        )
        import(photo, pngBytes())
        step(hours = 26)
        // id 3: a three-page scan, no note.
        scan(pages = 3)
        step(hours = 3)
        // id 4: an import without a photo time (captured_at == added_at), with a note.
        val noPhotoTime = import(pngBytes(width = 50))
        runBlocking { repository.updateNote(idOf(noPhotoTime), "Warranty until 2028") }
        step(hours = 1)
        // id 5: deleted below, leaving a gap in the ids.
        val gap = scan(pages = 1)
        step(hours = 48)
        // id 6: a two-page scan with a one-line note.
        val sixth = scan(pages = 2)
        runBlocking { repository.updateNote(idOf(sixth), "Parking") }
        step(hours = 2)
        // id 7: the highest id, deleted below, so only sqlite_sequence remembers it.
        val highest = scan(pages = 1)

        runBlocking {
            repository.deleteReceipt(idOf(gap))
            repository.deleteReceipt(idOf(highest))
        }

        dump(container.database)
        container.appScope.cancel()
        container.database.close()

        val file = context.getDatabasePath(name)
        val wal = File(file.path + "-wal")
        check(!wal.exists() || wal.length() == 0L) { "The fixture must be fully checkpointed" }
        target.parentFile!!.mkdirs()
        file.copyTo(target)
        println("Wrote ${target.absolutePath} (${target.length()} bytes)")
    }

    private fun dump(database: ReceiptDatabase) {
        val db = database.openHelper.readableDatabase
        println("user_version=${db.version}")
        db.query("SELECT identity_hash FROM room_master_table").use { c ->
            while (c.moveToNext()) println("identity_hash=${c.getString(0)}")
        }
        db.query("SELECT name, seq FROM sqlite_sequence ORDER BY name").use { c ->
            while (c.moveToNext()) println("sqlite_sequence ${c.getString(0)}=${c.getLong(1)}")
        }
        db.query(
            "SELECT id, uuid, captured_at, captured_utc_offset_min, added_at, source, note FROM receipts ORDER BY id",
        ).use { c ->
            while (c.moveToNext()) {
                val note = if (c.isNull(6)) "null" else "\"" + c.getString(6).replace("\n", "\\n") + "\""
                println(
                    "receipt(${c.getLong(0)}, \"${c.getString(1)}\", ${c.getLong(2)}L, ${c.getInt(3)}, " +
                        "${c.getLong(4)}L, \"${c.getString(5)}\", $note)",
                )
            }
        }
        db.query("SELECT id, receipt_id, page_index, file_name FROM receipt_pages ORDER BY id").use { c ->
            while (c.moveToNext()) {
                println("page(${c.getLong(0)}, ${c.getLong(1)}, ${c.getInt(2)}, \"${c.getString(3)}\")")
            }
        }
    }
}
