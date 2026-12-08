package com.mti.schedulewidget

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class WidgetUpdateWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        ScheduleWidgetProvider.updateAllWidgets(applicationContext)
        return Result.success()
    }
}
