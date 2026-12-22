package ru.doctorakb

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log

/**
 * Restores only a monitoring session that the user explicitly left enabled
 * before reboot. The foreground service posts its notification on startup.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        Log.i(TAG, "Boot receiver invoked: action=${intent?.action}")
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED &&
            intent?.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return
        if (!BatteryAlertSettings.isMonitoringEnabled(context)) {
            Log.i(TAG, "Restore skipped: monitoring was disabled")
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
        } catch (failure: RuntimeException) {
            Log.e(TAG, "Platform rejected monitoring restore after boot", failure)
        }
    }

    private companion object {
        const val TAG = "BatteryBootReceiver"
    }
}
