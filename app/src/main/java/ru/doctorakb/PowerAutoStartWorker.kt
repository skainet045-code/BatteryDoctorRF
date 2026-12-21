package ru.doctorakb

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.content.pm.ServiceInfo
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** Queues a system-managed job that becomes eligible when the device is charging. */
object PowerAutoStart {
    private const val UNIQUE_WORK = "doctor-akb-auto-start-on-power"

    fun schedule(context: Context) {
        val request = OneTimeWorkRequestBuilder<PowerAutoStartWorker>()
            .setConstraints(Constraints.Builder().setRequiresCharging(true).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(UNIQUE_WORK, ExistingWorkPolicy.KEEP, request)
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK)
    }
}

class PowerAutoStartWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        if (!BatteryAlertSettings.load(applicationContext).autoStartOnPower) return Result.success()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            applicationContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "Auto-start deferred: notification permission is missing")
            return Result.retry()
        }

        return try {
            BatteryNotifications.createChannels(applicationContext)
            val notification = BatteryNotifications.buildOngoing(applicationContext, null)
            val foreground = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ForegroundInfo(
                    AUTO_START_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                ForegroundInfo(AUTO_START_NOTIFICATION_ID, notification)
            }
            setForeground(foreground)

            val serviceIntent = Intent(applicationContext, BatteryMonitorService::class.java)
                .setAction(BatteryMonitorService.ACTION_AUTO_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                applicationContext.startForegroundService(serviceIntent)
            } else {
                applicationContext.startService(serviceIntent)
            }
            Result.success()
        } catch (failure: IllegalStateException) {
            // WorkManager retries if the platform/OEM temporarily rejects the service start.
            Log.w(TAG, "Could not start battery monitoring from charging work", failure)
            Result.retry()
        } catch (failure: SecurityException) {
            Log.e(TAG, "Permission denied while starting battery monitoring", failure)
            Result.retry()
        }
    }

    private companion object {
        const val TAG = "PowerAutoStartWorker"
        const val AUTO_START_NOTIFICATION_ID = 4102
    }
}
