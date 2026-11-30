package com.receiptvault.app.data

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Saves to the gallery run in the application scope (docs/plans/step-4c-share-receipt.md, section 10.2, as implemented
 * after the UX review): a save outlives whoever started it, one save per receipt at a time, and every finished save
 * waits as an outcome until a screen has shown it.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class GallerySaveJobsTest {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After
    fun tearDown() {
        appScope.cancel()
    }

    private fun pages(n: Int) = (1..n).map { GalleryPage(it, File("page-$it.jpg"), "receipt-page-$it.jpg", "image/jpeg") }

    @Test
    fun aSave_outlivesTheScreenThatStartedIt_andItsOutcomeWaitsToBeShown(): Unit = runBlocking {
        val release = CompletableDeferred<Unit>()
        val jobs = GallerySaveJobs(appScope) {
            release.await()
            GallerySaveResult.Saved(it.size)
        }
        // The receipt screen's own scope, cleared when the screen is left.
        val screenScope = CoroutineScope(Job())
        screenScope.cancel()

        assertTrue(jobs.start(receiptId = 7, pages = pages(2)))
        assertEquals(setOf(7L), jobs.running.value)
        release.complete(Unit)

        val outcome = withTimeout(10_000) { jobs.outcomes.first { it.isNotEmpty() } }.single()
        assertEquals(GallerySaveResult.Saved(2), outcome.result)
        withTimeout(10_000) { jobs.running.first { it.isEmpty() } }
        jobs.onOutcomeShown(outcome.id)
        assertTrue(jobs.outcomes.value.isEmpty())
    }

    @Test
    fun oneSavePerReceipt_atATime_andOutcomesInTheOrderTheyFinished(): Unit = runBlocking {
        val gates = mapOf(1 to CompletableDeferred<GallerySaveResult>(), 2 to CompletableDeferred<GallerySaveResult>())
        val jobs = GallerySaveJobs(appScope) { pages -> gates.getValue(pages.size).await() }

        assertTrue(jobs.start(receiptId = 1, pages = pages(1)))
        assertFalse("The same receipt's save already runs", jobs.start(receiptId = 1, pages = pages(1)))
        assertTrue(jobs.start(receiptId = 2, pages = pages(2)))
        assertEquals(setOf(1L, 2L), jobs.running.value)

        gates.getValue(2).complete(GallerySaveResult.NoSpace(5_000))
        withTimeout(10_000) { jobs.outcomes.first { it.size == 1 } }
        gates.getValue(1).complete(GallerySaveResult.Failed)
        val outcomes = withTimeout(10_000) { jobs.outcomes.first { it.size == 2 } }

        assertEquals(listOf(GallerySaveResult.NoSpace(5_000), GallerySaveResult.Failed), outcomes.map { it.result })
        withTimeout(10_000) { jobs.running.first { it.isEmpty() } }
        jobs.onOutcomeShown(outcomes[0].id)
        assertEquals(listOf(outcomes[1]), jobs.outcomes.value)
    }

    @Test
    fun anOutcomeIsClaimedByOneScreenAtATime_releasedForTheNext_andClearedOnceShown(): Unit = runBlocking {
        val jobs = GallerySaveJobs(appScope) { GallerySaveResult.Saved(it.size) }
        val receiptScreen = Any()
        val list = Any()
        assertFalse("Nothing to claim yet", jobs.claim(1, receiptScreen))

        assertTrue(jobs.start(receiptId = 4, pages = pages(1)))
        val id = withTimeout(10_000) { jobs.outcomes.first { it.isNotEmpty() } }.single().id

        assertTrue(jobs.claim(id, receiptScreen))
        assertTrue("Claiming again is fine", jobs.claim(id, receiptScreen))
        assertFalse("Another screen cannot", jobs.claim(id, list))
        jobs.release(id, list)
        assertEquals(mapOf(id to receiptScreen), jobs.claims.value)

        jobs.release(id, receiptScreen)
        assertTrue(jobs.claim(id, list))
        jobs.onOutcomeShown(id)
        assertTrue(jobs.outcomes.value.isEmpty())
        assertTrue(jobs.claims.value.isEmpty())
        assertFalse(jobs.claim(id, receiptScreen))
    }

    @Test
    fun aSaveThatThrows_isFailed(): Unit = runBlocking {
        val jobs = GallerySaveJobs(appScope) { throw IllegalStateException("boom") }

        assertTrue(jobs.start(receiptId = 3, pages = pages(1)))

        val outcome = withTimeout(10_000) { jobs.outcomes.first { it.isNotEmpty() } }.single()
        assertEquals(GallerySaveResult.Failed, outcome.result)
        withTimeout(10_000) { jobs.running.first { it.isEmpty() } }
    }
}
