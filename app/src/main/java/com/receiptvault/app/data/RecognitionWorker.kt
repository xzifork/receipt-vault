package com.receiptvault.app.data

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.receiptvault.app.ReceiptVaultApp
import kotlinx.coroutines.CancellationException

/**
 * Background text recognition through WorkManager: one run reads every pending page ([PageRecognition]). Every run
 * ends with success, also when it returns early (for example in a process Android started in the background, where the
 * database is not open): a retry would only run again where nothing can be read. The pages left are read by the run
 * the app starts when its screen has opened the database, after a save or an import, and when the model arrives.
 */
class RecognitionWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? ReceiptVaultApp ?: return Result.success()
        try {
            app.container.pageRecognition.readPendingPages()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Text recognition stopped; the pages left are read by a later run", e)
        }
        return Result.success()
    }

    companion object {
        private const val TAG = "RecognitionWorker"

        /** The unique work's name. */
        const val WORK_NAME = "read-pending-pages"

        /**
         * Starts a run, or adds one after the run that is queued or running (APPEND_OR_REPLACE), so a run that started
         * before the database was open, or that is just finishing, never swallows this request.
         */
        fun enqueue(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                OneTimeWorkRequestBuilder<RecognitionWorker>().build(),
            )
        }
    }
}
