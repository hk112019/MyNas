package com.hang.mynas.feature.backup.data

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** 周期巡检：每 15 分钟唤醒一次，按每个任务自己的周期决定是否需要同步。 */
class BackupWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val store = BackupStore(applicationContext)
        val engine = BackupSyncEngine(applicationContext, store)
        val now = System.currentTimeMillis()
        store.tasks.value
            .filter { task ->
                task.enabled &&
                    now - task.lastRunMillis >= task.intervalMinutes.coerceAtLeast(15) * 60_000L
            }
            .forEach { task -> runCatching { engine.sync(task) } }
        return Result.success()
    }

    companion object {
        private const val UNIQUE_NAME = "mynas_auto_backup"

        fun ensureScheduled(context: Context) {
            val request = PeriodicWorkRequestBuilder<BackupWorker>(15, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniquePeriodicWork(UNIQUE_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
