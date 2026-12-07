package com.elias.makhazen.data.backup

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.elias.makhazen.MakhazenApp
import com.elias.makhazen.domain.model.BackupFrequency
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

class AutoBackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? MakhazenApp ?: return Result.failure()
        val settings = app.settingsStore.stateFlow.first()
        if (settings.backupFrequency == BackupFrequency.OFF) return Result.success()

        return runCatching {
            val zipFile = app.backupManager.createBackupZip(isAuto = true)
            if (settings.driveSyncEnabled) {
                val token = app.driveAuthTokenProvider()
                if (!token.isNullOrBlank()) {
                    val res = app.driveSyncClient.uploadBackupZip(token, zipFile)
                    if (res.isSuccess) {
                        app.settingsStore.setDriveSync(
                            enabled = true,
                            email = settings.driveAccountEmail,
                            timestamp = System.currentTimeMillis()
                        )
                    }
                }
            }
            Result.success()
        }.getOrElse {
            Result.retry()
        }
    }

    companion object {
        private const val WORK_NAME = "makhazen_auto_backup"

        fun schedule(context: Context, frequency: BackupFrequency) {
            runCatching {
                val wm = WorkManager.getInstance(context.applicationContext)
                if (frequency == BackupFrequency.OFF) {
                    wm.cancelUniqueWork(WORK_NAME)
                    return@runCatching
                }
                val request = PeriodicWorkRequestBuilder<AutoBackupWorker>(
                    frequency.intervalDays.coerceAtLeast(1L),
                    TimeUnit.DAYS
                ).build()
                wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
            }
        }
    }
}
