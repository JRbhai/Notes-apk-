package com.example.domain.backup

import android.content.Context
import androidx.work.*
import com.example.core.prefs.UserPreferencesRepository
import com.example.data.local.AlineDatabase
import com.example.domain.export.DocumentExportImportManager
import java.util.concurrent.TimeUnit

class AutoBackupWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return try {
            val db = AlineDatabase.getInstance(applicationContext)
            val file = DocumentExportImportManager.createFullBackupFile(applicationContext, db, password = null)
            val prefs = UserPreferencesRepository(applicationContext)
            prefs.recordLocalBackup(
                time = System.currentTimeMillis(),
                sizeBytes = file.length(),
                status = "Auto-backup saved (${file.name})"
            )
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val WORK_NAME = "aline_auto_local_backup"

        fun schedulePeriodicBackup(context: Context, enabled: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (!enabled) {
                wm.cancelUniqueWork(WORK_NAME)
                return
            }
            val req = PeriodicWorkRequestBuilder<AutoBackupWorker>(24, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build()
            wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, req)
        }
    }
}
