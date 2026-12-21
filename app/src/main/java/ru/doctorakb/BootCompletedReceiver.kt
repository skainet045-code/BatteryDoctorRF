package ru.doctorakb

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log

/**
 * Restores only a monitoring session that the user explicitly left enabled
 * before reboot. Opening the app is not required after the next boot.
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        if (!BatteryAlertSettings.isMonitoringEnabled(context)) {
            Log.i(TAG, "Boot restore skipped: monitoring was disabled by the user")
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "Boot restore skipped: notification permission is missing")
            return
        }

        val serviceIntent = Intent(context, BatteryMonitorService::class.java)
            .setAction(BatteryMonitorService.ACTION_BOOT_RESTORE)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(serviceIntent)
            } else {
                context.startService(serviceIntent)
            }
            Log.i(TAG, "Requested monitoring restore after boot")
        } catch (failure: IllegalStateException) {
            Log.e(TAG, "Platform rejected monitoring restore after boot", failure)
        } catch (failure: SecurityException) {
            Log.e(TAG, "Permission denied while restoring monitoring after boot", failure)
        }
    }

    private companion object {
        const val TAG = "BootCompletedReceiver"
    }
}
