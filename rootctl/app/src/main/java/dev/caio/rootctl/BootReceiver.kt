package dev.caio.rootctl

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * telnetd may start minutes after boot, so applying the lock once is not enough.
 * WorkManager survives process death and gives retry with backoff for free, which
 * beats a hand-rolled AlarmManager/Handler loop. The worker retries for up to ~5 minutes.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        // The choice lives on the watch (root-only file), so the worker reads it once telnetd is up.
        enqueueLockRetry(context)
    }
}

fun enqueueLockRetry(context: Context) {
    val request = OneTimeWorkRequestBuilder<ApplyLockWorker>()
        .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
        .build()
    WorkManager.getInstance(context)
        .enqueueUniqueWork("apply-lock", ExistingWorkPolicy.REPLACE, request)
}

class ApplyLockWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        return try {
            val lock = NetworkLock()
            if (lock.isWanted()) lock.lock()
            Result.success()
        } catch (e: Exception) {
            // Linear 30 s backoff: about 10 attempts fit in 5 minutes.
            if (runAttemptCount >= MAX_ATTEMPTS) Result.failure() else Result.retry()
        }
    }

    private companion object {
        const val MAX_ATTEMPTS = 10
    }
}
