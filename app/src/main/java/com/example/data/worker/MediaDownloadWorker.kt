package com.example.data.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.SafiApplication
import com.example.data.network.DownloadNotificationHelper

class MediaDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val recordId = inputData.getLong(KEY_RECORD_ID, -1L)
        if (recordId <= 0L) return Result.failure()

        val app = applicationContext as? SafiApplication ?: return Result.failure()
        val record = app.database.downloadRecordDao().getById(recordId) ?: return Result.success()

        val notificationHelper = DownloadNotificationHelper(applicationContext)
        try {
            setForeground(
                notificationHelper.createForegroundInfo(
                    recordId = recordId,
                    title = record.title,
                    progressPercent = -1
                )
            )
        } catch (_: Exception) {
        }

        return app.downloadRepository.executeDownloadForWorker(
            recordId = recordId,
            onForegroundUpdate = { percent ->
                try {
                    setForeground(
                        notificationHelper.createForegroundInfo(
                            recordId = recordId,
                            title = record.title,
                            progressPercent = percent
                        )
                    )
                } catch (_: Exception) {
                }
            }
        )
    }

    companion object {
        const val KEY_RECORD_ID = "record_id"
        fun uniqueWorkName(recordId: Long): String = "safi_download_$recordId"
    }
}
