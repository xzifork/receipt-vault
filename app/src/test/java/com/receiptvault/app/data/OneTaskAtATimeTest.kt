package com.receiptvault.app.data

import com.google.android.gms.tasks.TaskCompletionSource
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * ML Kit tasks cannot be cancelled: after a timeout the next recognition waits until the first one has finished, within
 * its own deadline.
 */
class OneTaskAtATimeTest {

    @Test
    fun result_isReturned() = runBlocking {
        val tasks = OneTaskAtATime(timeoutMs = 5_000)
        assertEquals("text", tasks.run { TaskCompletionSource<String>().apply { setResult("text") }.task })
    }

    @Test
    fun error_isThrown_andTheNextTaskCanStart() = runBlocking {
        val tasks = OneTaskAtATime(timeoutMs = 5_000)
        val failure = IllegalStateException("broken")
        val thrown = runCatching { tasks.run { TaskCompletionSource<String>().apply { setException(failure) }.task } }
        // Coroutines may rethrow a copy of the exception, so compare its message.
        assertEquals("broken", thrown.exceptionOrNull()!!.message)
        assertEquals("next", tasks.run { TaskCompletionSource<String>().apply { setResult("next") }.task })
    }

    @Test
    fun afterATimeout_theNextTaskStartsOnlyWhenTheFirstHasFinished() = runBlocking {
        val tasks = OneTaskAtATime(timeoutMs = 500)
        val first = TaskCompletionSource<String>()
        val timedOut = runCatching { tasks.run { first.task } }.exceptionOrNull()
        assertEquals(RecognitionTimeoutException::class, timedOut!!::class)

        val starts = AtomicInteger()
        val started = CompletableDeferred<Unit>()
        val second = async(Dispatchers.Default) {
            tasks.run {
                starts.incrementAndGet()
                started.complete(Unit)
                TaskCompletionSource<String>().apply { setResult("second") }.task
            }
        }
        delay(100)
        assertEquals("Still waiting for the first task", 0, starts.get())

        first.setResult("late")
        withTimeout(5_000) { started.await() }
        assertEquals("second", second.await())
        assertEquals(1, starts.get())
    }

    @Test
    fun aTaskThatNeverFinishes_makesTheNextOneTimeOut_withinItsOwnDeadline() = runBlocking {
        val tasks = OneTaskAtATime(timeoutMs = 100)
        val hung = TaskCompletionSource<String>()
        assertEquals(RecognitionTimeoutException::class, runCatching { tasks.run { hung.task } }.exceptionOrNull()!!::class)

        val starts = AtomicInteger()
        val waited = withTimeout(5_000) {
            runCatching {
                tasks.run {
                    starts.incrementAndGet()
                    TaskCompletionSource<String>().apply { setResult("never started") }.task
                }
            }
        }
        assertEquals("Only waited", RecognizerBusyException::class, waited.exceptionOrNull()!!::class)
        assertEquals("Never started while the first runs", 0, starts.get())

        // Once the first task finishes, the next one runs.
        hung.setResult("late")
        assertEquals("next", tasks.run { TaskCompletionSource<String>().apply { setResult("next") }.task })
    }

    @Test
    fun awaitIdle_returnsOnlyOnceATimedOutTaskHasFinished() = runBlocking {
        val tasks = OneTaskAtATime(timeoutMs = 100)
        withTimeout(5_000) { tasks.awaitIdle() }
        val running = TaskCompletionSource<String>()
        runCatching { tasks.run { running.task } }

        val idle = async(Dispatchers.Default) { tasks.awaitIdle() }
        delay(200)
        assertFalse(idle.isCompleted)

        running.setResult("late")
        withTimeout(5_000) { idle.await() }
    }

    @Test
    fun aStartThatThrows_letsTheNextTaskStart() {
        val tasks = OneTaskAtATime(timeoutMs = 5_000)
        assertThrows(IllegalStateException::class.java) {
            runBlocking { tasks.run<String> { throw IllegalStateException("no client") } }
        }
        assertEquals("next", runBlocking { tasks.run { TaskCompletionSource<String>().apply { setResult("next") }.task } })
    }
}
