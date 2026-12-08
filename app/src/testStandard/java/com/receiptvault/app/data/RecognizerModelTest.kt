package com.receiptvault.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Standard build: a missing model is requested from Google Play services once, and its arrival starts a new run. */
@RunWith(AndroidJUnit4::class)
class RecognizerModelTest {

    private val available = AtomicBoolean(false)
    private val requests = AtomicInteger()
    private val runs = AtomicInteger()
    private var finish: ((Boolean) -> Unit)? = null
    private var requestFails = false

    private val model = RecognizerModel(
        isAvailable = { available.get() },
        requestInstall = { onFinished ->
            requests.incrementAndGet()
            if (requestFails) throw IllegalStateException("Play services refused")
            finish = onFinished
        },
        onInstalled = { runs.incrementAndGet() },
    )

    private fun ensure() = runBlocking { model.ensureAvailable() }

    @Test
    fun aModelOnThePhone_isUsed_andNothingIsRequested() {
        available.set(true)
        assertTrue(ensure())
        assertEquals(0, requests.get())
    }

    @Test
    fun aMissingModel_isRequestedOnce_andItsArrivalStartsARun() {
        assertFalse(ensure())
        assertFalse(ensure())
        assertFalse(ensure())
        assertEquals("Requested once while the download runs", 1, requests.get())
        assertEquals(0, runs.get())

        available.set(true)
        finish!!(true)

        assertEquals(1, runs.get())
        assertTrue(ensure())
        assertEquals(1, requests.get())
    }

    @Test
    fun aDownloadThatEndsWithoutTheModel_isRequestedAgainByTheNextRun() {
        assertFalse(ensure())
        finish!!(false)
        assertEquals(0, runs.get())

        assertFalse(ensure())
        assertEquals(2, requests.get())
    }

    @Test
    fun aRequestThatFails_isMadeAgainByTheNextRun() {
        requestFails = true
        assertFalse(ensure())
        assertFalse(ensure())
        assertEquals(2, requests.get())
        assertEquals(0, runs.get())
    }
}
