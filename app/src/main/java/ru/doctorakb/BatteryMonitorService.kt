package ru.doctorakb

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.tts.TextToSpeech
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale

/**
 * User-started foreground sampler. It records readings locally and evaluates
 * the user's alert preferences; it never uploads battery data.
 */
class BatteryMonitorService : Service() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sampleMutex = Mutex()
    private lateinit var batteryManager: BatteryManager
    private lateinit var store: BatteryStore
    private var textToSpeech: TextToSpeech? = null
    @Volatile private var speechReady = false
    @Volatile private var speechClosed = false
    private var receiverRegistered = false

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_BATTERY_CHANGED) {
                recordReading(intent)
            }
        }
    }

    private val periodicSampler = object : Runnable {
        override fun run() {
            val sticky = readStickyBatteryIntent()
            if (sticky != null) recordReading(sticky)
            mainHandler.postDelayed(this, SAMPLE_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        batteryManager = getSystemService(BatteryManager::class.java)
        store = BatteryStore(applicationContext)
        BatteryNotifications.createChannels(this)
        speechClosed = false
        textToSpeech = TextToSpeech(applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS && !speechClosed) {
                val languageStatus = textToSpeech?.setLanguage(Locale("ru", "RU"))
                speechReady = languageStatus != TextToSpeech.LANG_MISSING_DATA &&
                    languageStatus != TextToSpeech.LANG_NOT_SUPPORTED
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            BatteryAlertSettings.setMonitoringEnabled(this, false)
            mainHandler.removeCallbacks(periodicSampler)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
            return START_NOT_STICKY
        }

        if (intent?.action != ACTION_START && !BatteryAlertSettings.isMonitoringEnabled(this)) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        BatteryAlertSettings.setMonitoringEnabled(this, true)
        val initial = BatteryNotifications.buildOngoing(this, store.latestReading())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                BatteryNotifications.MONITOR_NOTIFICATION_ID,
                initial,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(BatteryNotifications.MONITOR_NOTIFICATION_ID, initial)
        }

        val sticky = registerBatteryReceiverIfNeeded()
        if (sticky != null) recordReading(sticky)
        mainHandler.removeCallbacks(periodicSampler)
        mainHandler.postDelayed(periodicSampler, SAMPLE_INTERVAL_MS)
        return START_STICKY
    }

    private fun readStickyBatteryIntent(): Intent? {
        @Suppress("DEPRECATION")
        return registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    }

    private fun registerBatteryReceiverIfNeeded(): Intent? {
        if (receiverRegistered) return null
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val sticky = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(batteryReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(batteryReceiver, filter)
        }
        receiverRegistered = true
        return sticky
    }

    private fun recordReading(intent: Intent) {
        val reading = BatteryReading.fromBatteryIntent(batteryManager, intent)
        serviceScope.launch {
            try {
                sampleMutex.withLock {
                    store.record(reading)
                    val alertSettings = BatteryAlertSettings.load(applicationContext)
                    val spokenMessages = BatteryNotifications.evaluate(
                        applicationContext,
                        reading,
                        alertSettings
                    )
                    if (alertSettings.voiceAlertsEnabled) {
                        spokenMessages.forEach(::speakAlert)
                    }
                    val updated = BatteryNotifications.buildOngoing(applicationContext, reading)
                    getSystemService(android.app.NotificationManager::class.java)
                        .notify(BatteryNotifications.MONITOR_NOTIFICATION_ID, updated)
                    BatteryInfoWidget().updateAll(applicationContext)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A single unavailable/invalid sample must not terminate monitoring.
            }
        }
    }

    private fun speakAlert(message: String) {
        if (!speechReady || speechClosed) return
        textToSpeech?.speak(message, TextToSpeech.QUEUE_ADD, null, "doctor-akb-alert")
    }

    override fun onDestroy() {
        speechClosed = true
        speechReady = false
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
        mainHandler.removeCallbacks(periodicSampler)
        if (receiverRegistered) {
            try {
                unregisterReceiver(batteryReceiver)
            } catch (_: IllegalArgumentException) {
                // Already unregistered by the platform.
            }
            receiverRegistered = false
        }
        serviceScope.cancel()
        store.close()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "ru.doctorakb.action.START_MONITORING"
        const val ACTION_STOP = "ru.doctorakb.action.STOP_MONITORING"
        private const val SAMPLE_INTERVAL_MS = 60_000L
    }
}
