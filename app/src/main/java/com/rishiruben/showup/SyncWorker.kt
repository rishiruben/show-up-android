// Show Up for Android. A modified, trimmed version of HC Webhook by MC.Naveen
// (https://github.com/mcnaveen/health-connect-webhook), AGPL-3.0. Modified December 2026; see NOTICE.
package com.rishiruben.showup

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val outcome = Sync.run(applicationContext)
        return if (!outcome.ok && outcome.retry && runAttemptCount < 3) Result.retry() else Result.success()
    }

    companion object {
        private const val NAME = "show-up-sync"

        /** About every 30 minutes while the phone has a network connection. */
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<SyncWorker>(30, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(NAME)
        }
    }
}
