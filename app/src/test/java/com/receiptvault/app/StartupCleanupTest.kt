package com.receiptvault.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * App start wipes only filesDir/staging/ (with the walk that never follows symbolic links). It must never sweep
 * receipts/ (a sweep would delete every image if the database were ever empty or unreadable) and never wipe the
 * scanner's output in cacheDir (a scan result can be delivered after a process restart).
 */
@RunWith(AndroidJUnit4::class)
class StartupCleanupTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun creatingTheContainerWipesOnlyStaging() {
        val leftoverStaging = File(context.filesDir, "staging/x/partial.jpg").apply {
            parentFile!!.mkdirs()
            writeBytes(byteArrayOf(1, 2, 3))
        }
        val orphanReceipt = File(
            context.filesDir,
            "receipts/3f2c8a9e-5b1d-4c7e-9a0f-1e2d3c4b5a69/0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d.jpg",
        ).apply {
            parentFile!!.mkdirs()
            writeBytes(byteArrayOf(4, 5, 6))
        }
        val scannerOutput = File(context.cacheDir, "mlkit_docscan_ui_client/scan.jpg").apply {
            parentFile!!.mkdirs()
            writeBytes(byteArrayOf(7, 8, 9))
        }

        // A symbolic link in staging pointing at data elsewhere: the wipe removes the link, never its target.
        val outside = File(context.filesDir, "elsewhere/keep.jpg").apply {
            parentFile!!.mkdirs()
            writeBytes(byteArrayOf(10, 11))
        }
        Files.createSymbolicLink(File(context.filesDir, "staging/link-to-dir").toPath(), outside.parentFile!!.toPath())
        Files.createSymbolicLink(File(context.filesDir, "staging/x/link-to-file").toPath(), outside.toPath())

        // The wipe is synchronous: it is done when the constructor returns, before any save can start.
        AppContainer(context, databaseName = "startup_cleanup_test.db")

        assertFalse(leftoverStaging.exists())
        assertFalse(Files.exists(File(context.filesDir, "staging").toPath(), LinkOption.NOFOLLOW_LINKS))
        assertArrayEquals("A link's target must survive the wipe", byteArrayOf(10, 11), outside.readBytes())
        assertTrue("An unreferenced receipt directory must not be deleted", orphanReceipt.exists())
        assertArrayEquals(byteArrayOf(4, 5, 6), orphanReceipt.readBytes())
        assertTrue("The scanner's cache output must not be wiped at startup", scannerOutput.exists())
    }
}
