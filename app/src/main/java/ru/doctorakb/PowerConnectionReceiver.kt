package ru.doctorakb

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log

/** Starts monitoring only after the user explicitly enables the auto-start option. */
class PowerConnectionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_POWER_CONNECTED) return
        val app = context.applicationContext
        if (!BatteryAlertSettings.load(app).autoStartOnPower) return
        if (BatteryAlertSettings.isMonitoringEnabled(app)) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "Auto-start skipped: notification permission is not granted")
            return
        }
        val serviceIntent = Intent(app, BatteryMonitorService::class.java).setAction(BatteryMonitorService.ACTION_START)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) app.startForegroundService(serviceIntent)
            else app.startService(serviceIntent)
        } catch (failure: IllegalStateException) {
            Log.e(TAG, "Android rejected automatic foreground-service start", failure)
        } catch (failure: SecurityException) {
            Log.e(TAG, "Permission denied while starting automatic monitoring", failure)
        }
    }
    private companion object { const val TAG = "PowerConnectionReceiver" }
}
