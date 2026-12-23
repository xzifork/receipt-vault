package com.receiptvault.app.data

import android.graphics.Bitmap
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * ML Kit Text Recognition (Latin script) on the phone. In the standard build its model comes from Google Play services;
 * in the build without them it is bundled in the APK. The client is created on first use, never in a process that only
 * starts.
 */
class MlKitTextReader {

    /** The recognizer client, created on first use and kept for the life of the process. */
    val client: TextRecognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    private val tasks = OneTaskAtATime(TIMEOUT_MS)

    /**
     * The words of [bitmap] turned upright by [rotationDegrees], their corners in the upright image. Throws
     * [RecognitionModelMissingException] when the model is not on the phone; after [TIMEOUT_MS],
     * [RecognitionTimeoutException] or [RecognizerBusyException] ([OneTaskAtATime.run]).
     */
    suspend fun read(bitmap: Bitmap, rotationDegrees: Int): List<LineReconstruction.Word> {
        val text = try {
            tasks.run { client.process(InputImage.fromBitmap(bitmap, rotationDegrees)) }
        } catch (e: MlKitException) {
            if (e.errorCode == MlKitException.UNAVAILABLE) throw RecognitionModelMissingException(e)
            throw e
        }
        return text.textBlocks.flatMap { block -> block.lines }.flatMap { line -> line.elements }.mapNotNull { element ->
            val corners = element.cornerPoints?.takeIf { it.size == 4 }?.flatMap { listOf(it.x.toFloat(), it.y.toFloat()) }
                ?: element.boundingBox?.let { box ->
                    listOf(box.left, box.top, box.right, box.top, box.right, box.bottom, box.left, box.bottom).map { it.toFloat() }
                }
                ?: return@mapNotNull null
            LineReconstruction.Word(element.text, corners.toFloatArray())
        }
    }

    /** Returns once the last recognition has finished, also one that timed out and keeps running. */
    suspend fun awaitIdle() = tasks.awaitIdle()

    private companion object {
        /** The longest a page may take, the wait for an earlier task included. */
        const val TIMEOUT_MS = 60_000L
    }
}

/**
 * Runs Play services [Task]s one at a time. A Task cannot be cancelled: after a timeout (or when the caller is
 * cancelled) it keeps running, and the next one starts only once it has finished, so two recognitions never run at once.
 */
class OneTaskAtATime(private val timeoutMs: Long) {
    private val busy = Mutex()

    /**
     * Starts [start]'s task once the previous one has finished, and returns its result. When the wait for the previous
     * task and this task's own run together take longer than [timeoutMs], throws [RecognitionTimeoutException] if the
     * task was started and [RecognizerBusyException] if it was not, so a task that never finishes cannot hold up the
     * ones after it for longer.
     */
    suspend fun <T : Any> run(start: () -> Task<T>): T {
        var started = false
        return withTimeoutOrNull(timeoutMs) {
            busy.lock()
            started = true
            val task = try {
                start()
            } catch (e: Throwable) {
                busy.unlock()
                throw e
            }
            // Released when the task finishes, not when this caller stops waiting.
            task.addOnCompleteListener(Runnable::run) { busy.unlock() }
            task.await()
        } ?: throw if (started) RecognitionTimeoutException() else RecognizerBusyException()
    }

    /** Returns once no task runs, however long that takes. */
    suspend fun awaitIdle() {
        busy.withLock {}
    }

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { continuation ->
        addOnCompleteListener(Runnable::run) { task ->
            val error = task.exception
            when {
                error != null -> continuation.resumeWithException(error)
                task.isCanceled -> continuation.resumeWithException(IllegalStateException("The task was cancelled"))
                else -> continuation.resume(task.result)
            }
        }
    }
}

/** A recognition took longer than allowed; the task itself keeps running until it finishes. */
class RecognitionTimeoutException : Exception("Text recognition timed out")

/** A recognition was never started, because an earlier one still ran when its time was up. */
class RecognizerBusyException : Exception("An earlier text recognition still runs")
