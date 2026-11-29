package com.receiptvault.app.data.archive

import android.app.Application
import android.content.Context
import android.graphics.Color
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.testutil.ArchiveTestVault
import com.receiptvault.app.testutil.MutableClock
import com.receiptvault.app.testutil.fakeHeicBytes
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.noisyJpegBytes
import com.receiptvault.app.testutil.pngBytes
import com.receiptvault.app.testutil.webpBytes
import com.receiptvault.app.testutil.withExif
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Temporary: generates app/src/test/resources/archives/format-v1.zip once with this version's code (synthetic content
 * only), like step 3c's v1-from-main.db. Removed in the next commit, once the fixture is committed; from then on
 * ArchiveFormatV1FixtureTest restores the committed file forever.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class GenerateFormatV1FixtureTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun generate() {
        val start = Instant.parse("2026-11-20T09:00:00Z")
        // Nepal, UTC+05:45: scans record a 45-minute offset.
        val clock = MutableClock(start, ZoneId.of("Asia/Kathmandu"))
        val vault = ArchiveTestVault(context, clock)
        try {
            // A scan with two pages, its note edited an hour later (line breaks, non-ASCII, emoji).
            val scan = vault.scan(jpegBytes(color = Color.WHITE), jpegBytes(width = 50, color = Color.LTGRAY))
            clock.advance(Duration.ofHours(1))
            vault.note(scan, "Hardware store\nwarranty 2 years · Café Ünïcode 🧾")
            // An import with a photo time in UTC−05:00.
            clock.advance(Duration.ofHours(1))
            vault.import(
                withExif(
                    jpegBytes(width = 44, color = Color.YELLOW),
                    "jpg",
                    mapOf(
                        ExifInterface.TAG_DATETIME_ORIGINAL to "2026:11:18 18:22:05",
                        ExifInterface.TAG_OFFSET_TIME_ORIGINAL to "-05:00",
                    ),
                ),
            )
            // An import without a photo time (captured_at == added_at), WebP, HEIC and PNG combined, no note.
            clock.advance(Duration.ofHours(1))
            vault.import(webpBytes(color = Color.CYAN), fakeHeicBytes(), pngBytes(color = Color.MAGENTA))
            // A scan moved to the trash an hour later.
            clock.advance(Duration.ofHours(1))
            val trashed = vault.scan(noisyJpegBytes(), note = "In the trash")
            clock.advance(Duration.ofHours(1))
            vault.moveToTrash(trashed)
            // A scan whose only page file was lost on the phone: exported with "pages": [].
            clock.advance(Duration.ofHours(1))
            val lost = vault.scan(jpegBytes(width = 30, color = Color.BLACK), note = "Page lost")
            vault.pageFiles(lost).single().delete()
            clock.advance(Duration.ofHours(1))

            val saved = vault.export("format-v1.zip")
            assertEquals(5, saved.receiptCount)
            assertEquals(1, saved.unreadablePages)

            val target = File("src/test/resources/archives/format-v1.zip")
            target.parentFile!!.mkdirs()
            vault.docs.file(vault.docs.uri("format-v1.zip")).copyTo(target, overwrite = true)
        } finally {
            vault.close()
        }
    }
}
