package com.receiptvault.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.gms.common.ConnectionResult
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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

    private var playServices = ConnectionResult.SUCCESS

    private val model = RecognizerModel(
        playServices = { RecognizerModel.readingState(playServices) },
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
        assertEquals(ReadingState.READING, ensure())
        assertEquals(0, requests.get())
    }

    @Test
    fun withoutUsableGooglePlayServices_nothingIsRequested() {
        playServices = ConnectionResult.SERVICE_VERSION_UPDATE_REQUIRED
        assertEquals(ReadingState.PLAY_SERVICES_OUTDATED, ensure())
        listOf(ConnectionResult.SERVICE_MISSING, ConnectionResult.SERVICE_DISABLED, ConnectionResult.SERVICE_INVALID).forEach {
            playServices = it
            assertEquals(ReadingState.PLAY_SERVICES_MISSING, ensure())
        }
        assertEquals(0, requests.get())
    }

    @Test
    fun aMissingModel_isRequestedOnce_andItsArrivalStartsARun() {
        assertEquals(ReadingState.NEEDS_INTERNET, ensure())
        assertEquals(ReadingState.NEEDS_INTERNET, ensure())
        assertEquals(ReadingState.NEEDS_INTERNET, ensure())
        assertEquals("Requested once while the download runs", 1, requests.get())
        assertEquals(0, runs.get())

        available.set(true)
        finish!!(true)

        assertEquals(1, runs.get())
        assertEquals(ReadingState.READING, ensure())
        assertEquals(1, requests.get())
    }

    @Test
    fun aDownloadThatEndsWithoutTheModel_isRequestedAgainByTheNextRun() {
        assertEquals(ReadingState.NEEDS_INTERNET, ensure())
        finish!!(false)
        assertEquals(0, runs.get())

        assertEquals(ReadingState.NEEDS_INTERNET, ensure())
        assertEquals(2, requests.get())
    }

    @Test
    fun aRequestThatFails_isMadeAgainByTheNextRun() {
        requestFails = true
        assertEquals(ReadingState.NEEDS_INTERNET, ensure())
        assertEquals(ReadingState.NEEDS_INTERNET, ensure())
        assertEquals(2, requests.get())
        assertEquals(0, runs.get())
    }
}
