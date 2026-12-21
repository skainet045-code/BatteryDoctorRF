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
import android.os.PowerManager
import android.os.SystemClock
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.util.Log
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale

/** User-started local battery sampler; no battery data is uploaded. */
class BatteryMonitorService : Service() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sampleMutex = Mutex()
    private lateinit var batteryManager: BatteryManager
    private lateinit var store: BatteryStore
    private lateinit var idleDrainTracker: IdleDrainTracker
    private lateinit var dischargeActivityTracker: DischargeActivityTracker
    private var textToSpeech: TextToSpeech? = null
    @Volatile private var speechReady = false
    @Volatile private var speechClosed = false
    private val pendingSpeechLock = Any()
    private val pendingVoiceAlerts = ArrayDeque<String>()
    @Volatile private var screenOff = false
    private var receiverRegistered = false
    private var screenReceiverRegistered = false
    private var powerReceiverRegistered = false
    private var explicitStopRequested = false
    private var startedAutomaticallyByPower = false
    private var hasEnteredForeground = false
    @Volatile private var shutdownCleanupCompleted = false

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_BATTERY_CHANGED) recordReading(intent)
        }
    }
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    screenOff = true
                    dischargeActivityTracker.onScreenStateChanged(true)
                }
                Intent.ACTION_SCREEN_ON -> {
                    screenOff = false
                    dischargeActivityTracker.onScreenStateChanged(false)
                    serviceScope.launch { runCatching { idleDrainTracker.finish() } }
                }
            }
        }
    }
    private val powerConnectionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            // A cable transition is a high-value telemetry event: sample immediately
            // instead of waiting for the next periodic tick.
            if (intent?.action == Intent.ACTION_POWER_CONNECTED ||
                intent?.action == Intent.ACTION_POWER_DISCONNECTED
            ) {
                readStickyBatteryIntent()?.let(::recordReading)
            }
            if (!PowerDisconnectPolicy.shouldStopAfterDisconnect(
                    autoStartEnabled = BatteryAlertSettings.load(applicationContext).autoStartOnPower,
                    startedAutomatically = startedAutomaticallyByPower
                )) return
            when (intent?.action) {
                Intent.ACTION_POWER_CONNECTED -> mainHandler.removeCallbacks(autoStopAfterDisconnect)
                Intent.ACTION_POWER_DISCONNECTED -> {
                    mainHandler.removeCallbacks(autoStopAfterDisconnect)
                    mainHandler.postDelayed(autoStopAfterDisconnect, AUTO_STOP_DELAY_MS)
                }
            }
        }
    }
    private val autoStopAfterDisconnect = Runnable {
        if (PowerDisconnectPolicy.shouldStopAfterDisconnect(
                autoStartEnabled = BatteryAlertSettings.load(applicationContext).autoStartOnPower,
                startedAutomatically = startedAutomaticallyByPower
            ) && !isPowerConnected()) {
            startService(Intent(this, BatteryMonitorService::class.java).setAction(ACTION_STOP))
        }
    }

    private fun isPowerConnected(): Boolean {
        val sticky = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        return (sticky?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    }

    private val periodicSampler = object : Runnable {
        override fun run() {
            readStickyBatteryIntent()?.let(::recordReading)
            mainHandler.postDelayed(this, SAMPLE_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        batteryManager = getSystemService(BatteryManager::class.java)
        store = BatteryStore(applicationContext)
        idleDrainTracker = IdleDrainTracker(applicationContext)
        screenOff = !(getSystemService(PowerManager::class.java)?.isInteractive ?: true)
        dischargeActivityTracker = DischargeActivityTracker(applicationContext)
        dischargeActivityTracker.resume(screenOff)
        BatteryNotifications.createChannels(this)
        speechClosed = false
        textToSpeech = TextToSpeech(applicationContext) { status ->
            if (status != TextToSpeech.SUCCESS || speechClosed) {
                speechReady = false
                Log.w(TAG, "Text-to-speech initialization failed: status=$status")
                return@TextToSpeech
            }
            val engine = textToSpeech ?: return@TextToSpeech
            runCatching {
                engine.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                val languageStatus = engine.setLanguage(Locale("ru", "RU"))
                speechReady = languageStatus != TextToSpeech.LANG_MISSING_DATA &&
                    languageStatus != TextToSpeech.LANG_NOT_SUPPORTED
                if (!speechReady) {
                    Log.w(TAG, "Russian TTS voice is unavailable: status=$languageStatus")
                } else {
                    flushPendingVoiceAlerts()
                }
            }.onFailure {
                speechReady = false
                Log.e(TAG, "Could not configure text-to-speech", it)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Once shutdown starts, reject any late start/reset command. The service scope is
        // being cancelled and the cleanup coroutine owns the final stopSelf call.
        if (explicitStopRequested && intent?.action != ACTION_STOP) {
            // MainActivity persists the requested state immediately after sending ACTION_START.
            // Undo that optimistic flag if this old service instance is still shutting down.
            if (intent?.action == ACTION_START) {
                BatteryAlertSettings.setMonitoringEnabled(this, false)
            }
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_AUTO_START -> {
                // Do not convert an already user-started session into an auto-managed one.
                if (!hasEnteredForeground) startedAutomaticallyByPower = true
            }
            ACTION_START -> {
                // An explicit in-app start must keep monitoring after unplugging.
                startedAutomaticallyByPower = false
                mainHandler.removeCallbacks(autoStopAfterDisconnect)
            }
        }
        if (intent?.action == ACTION_RESET_EXTREMA) {
            getSharedPreferences(BatteryAlertSettings.PREFERENCES, Context.MODE_PRIVATE).edit()
                .putLong(KEY_METRICS_RESET_AT, System.currentTimeMillis())
                .apply()
            getSystemService(android.app.NotificationManager::class.java).notify(
                BatteryNotifications.MONITOR_NOTIFICATION_ID,
                BatteryNotifications.buildOngoing(applicationContext, store.latestReading())
            )
            return START_STICKY
        }
        if (intent?.action == ACTION_STOP) {
            if (!explicitStopRequested) {
                explicitStopRequested = true
                mainHandler.removeCallbacks(periodicSampler)
                if (receiverRegistered) {
                    runCatching { unregisterReceiver(batteryReceiver) }
                    receiverRegistered = false
                }
                if (screenReceiverRegistered) {
                    runCatching { unregisterReceiver(screenReceiver) }
                    screenReceiverRegistered = false
                }

                // Stop accepting new work, then wait for every in-flight sample operation
                // to finish before closing SQLite or allowing backup import.
                val serviceJob = checkNotNull(serviceScope.coroutineContext[Job])
                CoroutineScope(Dispatchers.IO).launch {
                    serviceJob.cancelAndJoin()
                    runCatching { idleDrainTracker.finish() }
                    runCatching { dischargeActivityTracker.finish() }
                    runCatching { store.close() }
                    shutdownCleanupCompleted = true
                    BatteryAlertSettings.setMonitoringEnabled(this@BatteryMonitorService, false)
                    if (BatteryAlertSettings.load(applicationContext).autoStartOnPower && !isPowerConnected()) {
                        PowerAutoStart.schedule(applicationContext)
                    }
                    withContext(Dispatchers.Main.immediate) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        // A repeated or late start command may advance startId during cleanup.
                        // Stop unconditionally after shutdown has fully completed.
                        stopSelf()
                    }
                }
            }
            return START_NOT_STICKY
        }
        if (intent?.action != ACTION_START && intent?.action != ACTION_AUTO_START && intent?.action != ACTION_BOOT_RESTORE && !BatteryAlertSettings.isMonitoringEnabled(this)) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        BatteryAlertSettings.setMonitoringEnabled(this, true)
        val initial = BatteryNotifications.buildOngoing(this, store.latestReading())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(BatteryNotifications.MONITOR_NOTIFICATION_ID, initial, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else startForeground(BatteryNotifications.MONITOR_NOTIFICATION_ID, initial)
        hasEnteredForeground = true

        val sticky = registerBatteryReceiverIfNeeded()
        registerScreenReceiverIfNeeded()
        registerPowerReceiverIfNeeded()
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
    private fun registerScreenReceiverIfNeeded() {
        if (screenReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(screenReceiver, filter)
        }
        screenReceiverRegistered = true
    }

    private fun registerPowerReceiverIfNeeded() {
        if (powerReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(powerConnectionReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(powerConnectionReceiver, filter)
        }
        powerReceiverRegistered = true
    }

    private fun recordReading(intent: Intent) {
        // BatteryManager and optional sysfs reads may involve binder and filesystem I/O.
        // Keep them off the main thread used by broadcast receivers.
        val batteryIntent = Intent(intent)
        serviceScope.launch {
            try {
                val telemetrySettings = BatteryAlertSettings.load(applicationContext)
                val reading = KernelAndBatteryReader.read(
                    context = applicationContext,
                    manager = batteryManager,
                    intent = batteryIntent,
                    settings = telemetrySettings
                )
                sampleMutex.withLock {
                    store.record(reading)
                    idleDrainTracker.record(reading, screenOff)
                    dischargeActivityTracker.record(reading, screenOff)
                    val alertSettings = BatteryAlertSettings.load(applicationContext)
                    val spokenMessages = BatteryNotifications.evaluate(applicationContext, reading, alertSettings)
                    if (alertSettings.voiceAlertsEnabled) spokenMessages.forEach(::speakAlert)
                    val updated = BatteryNotifications.buildOngoing(applicationContext, reading)
                    getSystemService(android.app.NotificationManager::class.java)
                        .notify(BatteryNotifications.MONITOR_NOTIFICATION_ID, updated)
                    BatteryInfoWidget().updateAll(applicationContext)
                    BatteryWideWidgetReceiver.requestUpdate(applicationContext)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                // Keep sampling after a bad sample, but preserve diagnostics instead of
                // silently hiding failures that can also suppress alert delivery.
                Log.e(TAG, "Battery sample or alert evaluation failed", error)
            }
        }
    }

    private fun speakAlert(message: String) {
        if (speechClosed) return
        if (!speechReady) {
            synchronized(pendingSpeechLock) {
                if (!speechClosed && pendingVoiceAlerts.size < MAX_PENDING_VOICE_ALERTS) {
                    pendingVoiceAlerts.addLast(message)
                    Log.i(TAG, "Voice alert queued until TTS initialization completes")
                } else {
                    Log.w(TAG, "Voice alert could not be queued: TTS unavailable or queue full")
                }
            }
            return
        }
        speakReadyAlert(message)
    }

    private fun flushPendingVoiceAlerts() {
        val queued = synchronized(pendingSpeechLock) {
            buildList {
                while (pendingVoiceAlerts.isNotEmpty()) add(pendingVoiceAlerts.removeFirst())
            }
        }
        queued.forEach(::speakReadyAlert)
    }

    private fun speakReadyAlert(message: String) {
        if (!speechReady || speechClosed) return
        val result = textToSpeech?.speak(
            message,
            TextToSpeech.QUEUE_ADD,
            null,
            "doctor-akb-${System.currentTimeMillis()}"
        ) ?: TextToSpeech.ERROR
        if (result == TextToSpeech.ERROR) {
            Log.e(TAG, "Text-to-speech rejected a voice alert")
        } else {
            Log.i(TAG, "Voice alert accepted by TTS")
        }
    }

    override fun onDestroy() {
        if (!shutdownCleanupCompleted) {
            runCatching { idleDrainTracker.finish() }
            serviceScope.cancel()
            store.close()
            if (explicitStopRequested) BatteryAlertSettings.setMonitoringEnabled(this, false)
        }
        speechClosed = true
        speechReady = false
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
        mainHandler.removeCallbacks(periodicSampler)
        mainHandler.removeCallbacks(autoStopAfterDisconnect)
        if (powerReceiverRegistered) {
            runCatching { unregisterReceiver(powerConnectionReceiver) }
            powerReceiverRegistered = false
        }
        if (receiverRegistered) {
            runCatching { unregisterReceiver(batteryReceiver) }
            receiverRegistered = false
        }
        if (screenReceiverRegistered) {
            runCatching { unregisterReceiver(screenReceiver) }
            screenReceiverRegistered = false
        }
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "ru.doctorakb.action.START_MONITORING"
        const val ACTION_AUTO_START = "ru.doctorakb.action.AUTO_START_MONITORING"
        const val ACTION_BOOT_RESTORE = "ru.doctorakb.action.BOOT_RESTORE_MONITORING"
        const val ACTION_STOP = "ru.doctorakb.action.STOP_MONITORING"
        const val ACTION_RESET_EXTREMA = "ru.doctorakb.action.RESET_EXTREMA"
        const val ACTION_RESTORE_NOTIFICATION = "ru.doctorakb.action.RESTORE_MONITOR_NOTIFICATION"
        const val KEY_METRICS_RESET_AT = "session_metrics_reset_at"
        private const val SAMPLE_INTERVAL_MS = 5_000L
        private const val AUTO_STOP_DELAY_MS = 60_000L
        private const val MAX_PENDING_VOICE_ALERTS = 10
        private const val TAG = "BatteryMonitorService"
    }
}
