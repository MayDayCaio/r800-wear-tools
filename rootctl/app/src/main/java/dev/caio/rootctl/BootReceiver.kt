package dev.caio.rootctl

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * iptables rules do not survive a reboot, so the stored choice is applied again at boot.
 * It can only be applied through telnetd, which may start minutes after boot: until then
 * there is nothing to protect, and from then on the port is open until this worker gets in.
 * So the worker polls at a short fixed interval (see [BootRetry]) instead of waiting for
 * WorkManager's backoff, whose gaps grow by 30 s per attempt. It never gives up for good.
 *
 * What this cannot cover: the seconds between telnetd starting and the next poll, and a
 * watch with a screen lock that was not unlocked after the reboot (BOOT_COMPLETED is only
 * sent after the first unlock). Closing those needs the rules applied by the root boot
 * script that starts telnetd, before it listens.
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

/** Timing of the boot worker, kept apart from Android types so it can be unit tested. */
object BootRetry {
    /** Gap between two tries inside one run: the longest the port stays open once telnetd is up. */
    const val POLL_MS = 5_000L

    /** Runs that poll. They cover the first half hour after boot. */
    const val POLLING_RUNS = 3

    /** Under WorkManager's 10 minute limit for one run. */
    private const val WINDOW_MS = 9 * 60_000L

    /**
     * How long a run keeps polling. Later runs try once and leave the spacing to the
     * backoff (30 s more per attempt, capped at 5 hours by WorkManager), so a watch
     * without telnetd is not kept awake.
     */
    fun pollWindowMs(runAttemptCount: Int): Long = if (runAttemptCount < POLLING_RUNS) WINDOW_MS else 0L
}

class ApplyLockWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val deadline = SystemClock.elapsedRealtime() + BootRetry.pollWindowMs(runAttemptCount)
        while (true) {
            try {
                withContext(Dispatchers.IO) { NetworkLock().applyIfWanted() }
                return Result.success()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // telnetd is not up yet, or the rules did not go in: try again.
            }
            if (SystemClock.elapsedRealtime() + BootRetry.POLL_MS > deadline) break
            delay(BootRetry.POLL_MS)
        }
        // Never Result.failure(): that would end the work and leave the port open for good.
        return Result.retry()
    }
}
