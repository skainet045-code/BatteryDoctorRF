package ru.doctorakb

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * Restores a monitoring session that the user explicitly left enabled
 * before the device rebooted. The service posts its foreground notification
 * immediately in onStartCommand().
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        if (!BatteryAlertSettings.isMonitoringEnabled(context)) return

        val serviceIntent = Intent(context, BatteryMonitorService::class.java)
            .setAction(BatteryMonitorService.ACTION_AUTO_START)
        try {
            ContextCompat.startForegroundService(context, serviceIntent)
        } catch (error: RuntimeException) {
            // Android/OEM policy may defer or deny background starts on some devices.
            Log.e(TAG, "Could not restore battery monitoring after reboot", error)
        }
    }

    private companion object {
        const val TAG = "BatteryBootReceiver"
    }
}
