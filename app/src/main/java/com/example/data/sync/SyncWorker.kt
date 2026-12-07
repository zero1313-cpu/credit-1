package com.example.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.data.local.CreditLoggerDatabase
import com.example.data.remote.ApiException
import com.example.security.AuthStore
import java.util.concurrent.TimeUnit

object SyncScheduler {
    private const val PERIODIC_WORK = "credit_logger_periodic_sync"
    private const val IMMEDIATE_WORK = "credit_logger_immediate_sync"

    fun schedulePeriodic(context: Context) {
        val request = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(
                Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_WORK,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun scheduleImmediate(context: Context) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(
                Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            IMMEDIATE_WORK,
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    fun cancelAll(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_WORK)
        WorkManager.getInstance(context).cancelUniqueWork(IMMEDIATE_WORK)
    }
}

class SyncWorker(
    appContext: Context,
    params: androidx.work.WorkerParameters
) : androidx.work.CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val authStore = AuthStore(applicationContext)
        val session = authStore.currentSession() ?: return Result.success()
        if (session.accessToken.isBlank() && session.refreshToken.isBlank()) {
            return Result.success()
        }
        val db = CreditLoggerDatabase.getInstanceForScope(applicationContext, session.dbScope)
        return try {
            SyncEngine(applicationContext, db, authStore).syncNow()
            Result.success()
        } catch (error: ApiException) {
            // Configuration/account errors are not retryable. Network failures
            // are, so pending changes are pushed as soon as connectivity returns.
            if (error.code == com.example.data.remote.ApiErrors.NETWORK ||
                error.status == 0 ||
                error.status >= 500
            ) {
                Result.retry()
            } else {
                Result.success()
            }
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
