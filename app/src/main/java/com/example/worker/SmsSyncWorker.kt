package com.example.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.data.CompanionRepository

/**
 * WorkManager worker that flushes pending SMS items from Room in batches of up to 500
 * and polls ticket-updates as a periodic fallback whenever network connectivity is available,
 * pausing gracefully during HTTP 429 cooldowns.
 */
class SmsSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val repository = CompanionRepository(applicationContext)
        val state = repository.tokenStore.getStateOnce()
        if (!state.isPaired) {
            return Result.success()
        }

        if (repository.remainingCooldownSeconds() > 0L) {
            // Respect server HTTP 429 cooldown without hammering the endpoint.
            return Result.success()
        }

        val flushResult = repository.flushPendingQueue()
        if (!flushResult.rateLimited && repository.remainingCooldownSeconds() == 0L) {
            repository.pollTicketUpdates(notifyNewOrders = true)
        }

        return when {
            flushResult.rateLimited -> Result.success()
            flushResult.success -> Result.success()
            else -> Result.retry()
        }
    }
}
