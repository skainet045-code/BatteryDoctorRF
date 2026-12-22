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
    private var textToSpeech: TextToSpeech? = null
    @Volatile private var speechReady = false
    @Volatile private var speechClosed = false
    private val speechLock = Any()
    private val pendingSpeechAlerts = java.util.ArrayDeque<String>()
    @Volatile private var screenOff = false
    private var receiverRegistered = false
    private var screenReceiverRegistered = false
    private var powerReceiverRegistered = false
    private var explicitStopRequested = false
    private var startedAutomaticallyByPower = false
    private var hasEnteredForeground = false
    @Volatile private var shutdownCleanupCompleted = false
    @Volatile private var componentsInitialized = false
    @Volatile private var lastForegroundNotification: android.app.Notification? = null
    @Volatile private var firstReadingLogged = false
    @Volatile private var firstSuccessfulSampleLogged = false

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_BATTERY_CHANGED) recordReading(intent)
        }
    }
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> screenOff = true
                Intent.ACTION_SCREEN_ON -> {
                    screenOff = false
                    serviceScope.launch { runCatching { idleDrainTracker.finish() } }
                }
            }
        }
    }
    private val powerConnectionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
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

    private val foregroundNotificationWatchdog = object : Runnable {
        override fun run() {
            if (explicitStopRequested || !hasEnteredForeground) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val notificationManager = getSystemService(android.app.NotificationManager::class.java)
                val notificationsAllowed = notificationManager.areNotificationsEnabled() &&
                    notificationManager.getNotificationChannel(BatteryNotifications.MONITOR_CHANNEL_ID)
                        ?.importance != android.app.NotificationManager.IMPORTANCE_NONE
                val notificationIsVisible = if (!notificationsAllowed) {
                    true // Respect the user's app/channel notification settings.
                } else {
                    runCatching {
                        notificationManager.activeNotifications.any {
                            it.id == BatteryNotifications.MONITOR_NOTIFICATION_ID
                        }
                    }.onFailure {
                        Log.w(TAG, "Could not inspect active foreground notification", it)
                    }.getOrDefault(true)
                }
                if (!notificationIsVisible) {
                    lastForegroundNotification?.let { notification ->
                        runCatching { enterForeground(notification) }
                            .onSuccess { Log.i(TAG, "Restored dismissed foreground notification") }
                            .onFailure { Log.w(TAG, "Could not restore foreground notification", it) }
                    }
                }
            }
            mainHandler.postDelayed(this, FOREGROUND_NOTIFICATION_CHECK_MS)
        }
    }

    private val periodicSampler = object : Runnable {
        override fun run() {
            readStickyBatteryIntent()?.let(::recordReading)
            mainHandler.postDelayed(this, SAMPLE_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "Service onCreate; wallTimeMs=${System.currentTimeMillis()}, elapsedRealtimeMs=${SystemClock.elapsedRealtime()}")
        // Notification channels are the only prerequisite for immediate foreground
        // promotion. Keep database, sensor and TTS initialization out of this phase.
        BatteryNotifications.createChannels(this)
        Log.i(TAG, "Notification channels ready; elapsedRealtimeMs=${SystemClock.elapsedRealtime()}")
    }

    /**
     * Called only after startForeground() has made the service visible to Android.
     * These dependencies may touch SQLite, binder services, sysfs and the TTS engine.
     */
    private fun initializeMonitoringComponents() {
        if (componentsInitialized) return
        Log.i(TAG, "Monitoring component initialization started; elapsedRealtimeMs=${SystemClock.elapsedRealtime()}")
        batteryManager = getSystemService(BatteryManager::class.java)
        store = BatteryStore(applicationContext)
        idleDrainTracker = IdleDrainTracker(applicationContext)
        screenOff = !(getSystemService(PowerManager::class.java)?.isInteractive ?: true)
        speechClosed = false
        textToSpeech = TextToSpeech(applicationContext) { status ->
            if (status != TextToSpeech.SUCCESS || speechClosed) {
                speechReady = false
                synchronized(speechLock) { pendingSpeechAlerts.clear() }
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
                    synchronized(speechLock) { pendingSpeechAlerts.clear() }
                } else {
                    flushPendingSpeechAlerts()
                }
            }.onFailure {
                speechReady = false
                synchronized(speechLock) { pendingSpeechAlerts.clear() }
                Log.e(TAG, "Could not configure text-to-speech", it)
            }
        }
        componentsInitialized = true
        Log.i(TAG, "Monitoring components initialized; elapsedRealtimeMs=${SystemClock.elapsedRealtime()}")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.i(TAG, "onStartCommand entered: action=${intent?.action}, flags=$flags, startId=$startId, wallTimeMs=${System.currentTimeMillis()}, elapsedRealtimeMs=${SystemClock.elapsedRealtime()}")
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
            // A notification action can recreate a process-dead service. In that case
            // continue through normal startup instead of leaving an idle foreground service.
            if (MonitoringCommandPolicy.shouldReturnAfterReset(hasEnteredForeground)) {
                // Resetting chart extrema does not change the foreground notification content.
                return START_STICKY
            }
        }
        if (intent?.action == ACTION_STOP) {
            if (!explicitStopRequested) {
                explicitStopRequested = true
                mainHandler.removeCallbacks(periodicSampler)
                mainHandler.removeCallbacks(foregroundNotificationWatchdog)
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
                    if (componentsInitialized) {
                        runCatching { idleDrainTracker.finish() }
                        runCatching { store.close() }
                    }
                    shutdownCleanupCompleted = true
                    BatteryAlertSettings.setMonitoringEnabled(this@BatteryMonitorService, false)
                    if (BatteryAlertSettings.load(applicationContext).autoStartOnPower && !isPowerConnected()) {
                        PowerAutoStart.schedule(applicationContext)
                    }
                    withContext(Dispatchers.Main.immediate) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        getSystemService(android.app.NotificationManager::class.java)
                            .cancel(BatteryNotifications.BOOT_RESTORED_NOTIFICATION_ID)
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
        try {
            if (intent?.action == ACTION_BOOT_RESTORE) {
                // This notification is intentionally built from lightweight state only.
                // Promote before opening SQLite, reading sensors or initializing TTS.
                Log.i(TAG, "Boot restore: promoting to foreground; elapsedRealtimeMs=${SystemClock.elapsedRealtime()}")
                enterForeground(BatteryNotifications.buildBootRestored(this, ongoing = true))
                Log.i(TAG, "Boot restore: startForeground returned; elapsedRealtimeMs=${SystemClock.elapsedRealtime()}")
                getSystemService(android.app.NotificationManager::class.java).notify(
                    BatteryNotifications.BOOT_RESTORED_NOTIFICATION_ID,
                    BatteryNotifications.buildBootRestored(this, ongoing = false)
                )
                Log.i(TAG, "Boot restored notification posted; elapsedRealtimeMs=${SystemClock.elapsedRealtime()}")
            } else if (!hasEnteredForeground) {
                enterForeground(BatteryNotifications.buildStarting(this))
            }
            hasEnteredForeground = true
            mainHandler.removeCallbacks(foregroundNotificationWatchdog)
            mainHandler.postDelayed(foregroundNotificationWatchdog, FOREGROUND_NOTIFICATION_CHECK_MS)
            Log.i(TAG, "Foreground promotion completed; action=${intent?.action}, elapsedRealtimeMs=${SystemClock.elapsedRealtime()}")
        } catch (failure: RuntimeException) {
            // Android/OEM policy may reject foreground promotion (for example after boot).
            // Do not leave a stale "monitoring enabled" flag or crash the process.
            Log.e(TAG, "Could not promote battery monitor to foreground", failure)
            BatteryAlertSettings.setMonitoringEnabled(this, false)
            stopSelf(startId)
            return START_NOT_STICKY
        }

        // Defer all non-essential setup until after foreground promotion.
        try {
            initializeMonitoringComponents()
        } catch (failure: RuntimeException) {
            Log.e(TAG, "Monitoring component initialization failed", failure)
            BatteryAlertSettings.setMonitoringEnabled(this, false)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
            return START_NOT_STICKY
        }

        Log.i(TAG, "Registering battery and system receivers; elapsedRealtimeMs=${SystemClock.elapsedRealtime()}")
        val sticky = registerBatteryReceiverIfNeeded()
        registerScreenReceiverIfNeeded()
        registerPowerReceiverIfNeeded()
        Log.i(TAG, "Receivers registered; stickyBatteryIntentPresent=${sticky != null}, elapsedRealtimeMs=${SystemClock.elapsedRealtime()}")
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
        if (!firstReadingLogged) {
            firstReadingLogged = true
            Log.i(TAG, "First battery reading received; elapsedRealtimeMs=${SystemClock.elapsedRealtime()}")
        }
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
                if (!firstSuccessfulSampleLogged) {
                    firstSuccessfulSampleLogged = true
                    Log.i(TAG, "First battery telemetry sample read; temperatureTenthsC=${reading.temperatureTenthsC}, elapsedRealtimeMs=${SystemClock.elapsedRealtime()}")
                }
                sampleMutex.withLock {
                    store.record(reading)
                    idleDrainTracker.record(reading, screenOff)
                    val alertSettings = BatteryAlertSettings.load(applicationContext)
                    val spokenMessages = BatteryNotifications.evaluate(applicationContext, reading, alertSettings)
                    if (alertSettings.voiceAlertsEnabled) spokenMessages.forEach(::speakAlert)
                    updateForegroundNotification(reading)
                    BatteryInfoWidget().updateAll(applicationContext)
                    BatteryWideWidgetReceiver.requestUpdate(applicationContext)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (!firstSuccessfulSampleLogged) {
                    Log.w(TAG, "Battery telemetry sample failed before first successful read; elapsedRealtimeMs=${SystemClock.elapsedRealtime()}", failure)
                }
                // A single unavailable/invalid sample must not terminate monitoring.
            }
        }
    }
    private fun updateForegroundNotification(reading: BatteryReading?) {
        enterForeground(BatteryNotifications.buildOngoing(this, reading))
    }

    private fun enterForeground(notification: android.app.Notification) {
        lastForegroundNotification = notification
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                BatteryNotifications.MONITOR_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(BatteryNotifications.MONITOR_NOTIFICATION_ID, notification)
        }
    }

    private fun speakAlert(message: String) {
        val shouldSpeakNow = synchronized(speechLock) {
            if (speechClosed) {
                false
            } else if (speechReady) {
                true
            } else {
                if (pendingSpeechAlerts.size >= MAX_PENDING_SPEECH_ALERTS) {
                    pendingSpeechAlerts.removeFirst()
                }
                pendingSpeechAlerts.addLast(message)
                false
            }
        }
        if (shouldSpeakNow) speakNow(message)
    }

    private fun flushPendingSpeechAlerts() {
        val queued = synchronized(speechLock) {
            if (!speechReady || speechClosed) {
                emptyList()
            } else {
                buildList {
                    while (pendingSpeechAlerts.isNotEmpty()) {
                        add(pendingSpeechAlerts.removeFirst())
                    }
                }
            }
        }
        queued.forEach(::speakNow)
    }

    private fun speakNow(message: String) {
        if (!speechReady || speechClosed) return
        val result = textToSpeech?.speak(
            message,
            TextToSpeech.QUEUE_ADD,
            null,
            "doctor-akb-${System.currentTimeMillis()}"
        ) ?: TextToSpeech.ERROR
        if (result == TextToSpeech.ERROR) {
            Log.e(TAG, "Text-to-speech rejected a voice alert")
        }
    }

    override fun onDestroy() {
        if (!shutdownCleanupCompleted) {
            if (componentsInitialized) {
                runCatching { idleDrainTracker.finish() }
                store.close()
            }
            serviceScope.cancel()
            if (explicitStopRequested) BatteryAlertSettings.setMonitoringEnabled(this, false)
        }
        synchronized(speechLock) {
            speechClosed = true
            speechReady = false
            pendingSpeechAlerts.clear()
        }
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
        mainHandler.removeCallbacks(periodicSampler)
        mainHandler.removeCallbacks(foregroundNotificationWatchdog)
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
        const val KEY_METRICS_RESET_AT = "session_metrics_reset_at"
        private const val SAMPLE_INTERVAL_MS = 60_000L
        private const val FOREGROUND_NOTIFICATION_CHECK_MS = 1_000L
        private const val AUTO_STOP_DELAY_MS = 60_000L
        private const val MAX_PENDING_SPEECH_ALERTS = 8
        private const val TAG = "BatteryMonitorService"
    }
}
