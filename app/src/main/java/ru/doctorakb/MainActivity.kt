package ru.doctorakb

import android.Manifest
import android.app.Activity
import android.view.WindowManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings
import android.content.res.Configuration
import android.content.pm.PackageManager
import android.app.PictureInPictureParams
import android.os.BatteryManager
import android.os.PowerManager
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private var pipMode by mutableStateOf(false)
    private var nightClockMode by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val recovery = runCatching {
            AppBackupManager(applicationContext).recoverInterruptedImport()
            BatteryTelemetryManager.migrateLocalData(applicationContext)
        }
        if (recovery.isFailure) {
            Toast.makeText(this, "Не удалось восстановить данные после прерванного импорта. Повторите запуск позже.", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        setContent {
            DoctorApp(
                pipMode = pipMode,
                nightClockMode = nightClockMode,
                onEnterPip = { enterBatteryPictureInPicture() },
                onEnterNightClock = { nightClockMode = true },
                onExitNightClock = { nightClockMode = false }
            )
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pipMode = isInPictureInPictureMode
    }

    private fun enterBatteryPictureInPicture() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val builder = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                builder.setSeamlessResizeEnabled(true)
                // Enter PiP only after the user taps the in-app button.
                builder.setAutoEnterEnabled(false)
            }
            enterPictureInPictureMode(builder.build())
        }
    }
}

private data class DashboardSnapshot(
    val sessions: List<ChargeSession>,
    val capacity: BatteryHealthEstimate?,
    val latestReading: BatteryReading?,
    val sessionReadings: List<BatteryReading>,
    val graphReadings: List<BatteryReading>,
    val observedDischargeCycles: Double?
)

internal enum class Screen(val title: String) {
    CHARGE("Зарядка"),
    HEALTH("Здоровье АКБ"),
    CONTROL("Контроль"),
    HISTORY("История")
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun DoctorApp(pipMode: Boolean, nightClockMode: Boolean, onEnterPip: () -> Unit, onEnterNightClock: () -> Unit, onExitNightClock: () -> Unit) {
    val context = LocalContext.current
    val uiStatePreferences = remember(context) {
        context.getSharedPreferences("doctor_akb_ui_state", Context.MODE_PRIVATE)
    }
    var selected by remember {
        mutableStateOf(
            uiStatePreferences.getString("last_screen", Screen.CHARGE.name)
                ?.let { saved -> Screen.entries.firstOrNull { it.name == saved } }
                ?: Screen.CHARGE
        )
    }
    val screenScrollState = rememberScrollState()
    LaunchedEffect(selected) {
        screenScrollState.scrollTo(uiStatePreferences.getInt("scroll_" + selected.name, 0))
        snapshotFlow { screenScrollState.value }.collect { offset ->
            uiStatePreferences.edit().putInt("scroll_" + selected.name, offset).apply()
        }
    }
    var onboardingStep by remember { mutableStateOf(if (context.getSharedPreferences("doctor_akb_settings", Context.MODE_PRIVATE).getBoolean("onboarding_completed", false)) -1 else 0) }
    var reading by remember { mutableStateOf<BatteryReading?>(null) }
    val screenScope = rememberCoroutineScope()
    var sessions by remember { mutableStateOf(emptyList<ChargeSession>()) }
    var idleSessions by remember { mutableStateOf(emptyList<IdleDrainSession>()) }
    var estimatedCapacity by remember { mutableStateOf<BatteryHealthEstimate?>(null) }
    var sessionReadings by remember { mutableStateOf(emptyList<BatteryReading>()) }
    var graphReadings by remember { mutableStateOf(emptyList<BatteryReading>()) }
    var observedDischargeCycles by remember { mutableStateOf(0.0) }
    var settings by remember { mutableStateOf(BatteryAlertSettings.load(context)) }
    val cableRepository = remember(context) { CableTestRepository(context) }
    var cableRecords by remember { mutableStateOf(cableRepository.load()) }
    var usbTesterRecords by remember { mutableStateOf(cableRepository.loadUsbMeasurements()) }
    var monitoring by remember { mutableStateOf(BatteryAlertSettings.isMonitoringEnabled(context)) }
    var designCapacityText by remember {
        mutableStateOf(BatteryAlertSettings.designCapacityMah(context)?.toString() ?: "")
    }
    var notificationSettingsRequired by remember { mutableStateOf(false) }
    var notificationPermissionGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        )
    }
    var designCapacityError by remember { mutableStateOf(false) }
    var backupMessage by remember { mutableStateOf<String?>(null) }
    val backupManager = remember(context) { AppBackupManager(context) }
    val exportBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) backupMessage = runCatching {
            context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(backupManager.exportJson()) }
                ?: error("Не удалось открыть файл для записи.")
            "Резервная копия сохранена."
        }.getOrElse { "Ошибка экспорта: " + (it.message ?: "неизвестная ошибка") }
    }
    val importBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) backupMessage = runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: error("Не удалось прочитать файл.")
            backupManager.importJson(raw)
            settings = BatteryAlertSettings.load(context)
            designCapacityText = BatteryAlertSettings.designCapacityMah(context)?.toString() ?: ""
            cableRecords = cableRepository.load()
            usbTesterRecords = cableRepository.loadUsbMeasurements()
            idleSessions = IdleDrainTracker(context).load()
            "Резервная копия восстановлена. Перезапустите мониторинг, если он был активен."
        }.getOrElse { "Ошибка импорта: " + (it.message ?: "неизвестная ошибка") }
    }

    fun saveSettings(next: BatteryAlertSettings) {
        val autoStartChanged = settings.autoStartOnPower != next.autoStartOnPower
        settings = next
        next.save(context)
        if (autoStartChanged) {
            if (next.autoStartOnPower) PowerAutoStart.schedule(context) else PowerAutoStart.cancel(context)
        }
        // Apply OEM current-unit and polarity changes to every visible surface immediately.
        screenScope.launch {
            reading = withContext(Dispatchers.IO) { readCurrentBattery(context) }
        }
    }

    fun startMonitoringService() {
        val intent = Intent(context, BatteryMonitorService::class.java)
            .setAction(BatteryMonitorService.ACTION_START)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
        BatteryAlertSettings.setMonitoringEnabled(context, true)
        monitoring = true
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        notificationPermissionGranted = granted
        context.getSharedPreferences("doctor_akb_settings", Context.MODE_PRIVATE).edit()
            .putBoolean("notification_permission_requested", true).apply()
        if (granted) {
            notificationSettingsRequired = false
            startMonitoringService()
        } else {
            notificationSettingsRequired = (context as? Activity)
                ?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) != true
        }
    }

    fun requestMonitoringStart() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            val requestedBefore = context.getSharedPreferences("doctor_akb_settings", Context.MODE_PRIVATE)
                .getBoolean("notification_permission_requested", false)
            val permanentlyDenied = requestedBefore &&
                (context as? Activity)?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == false
            if (permanentlyDenied) notificationSettingsRequired = true
            else notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            notificationSettingsRequired = false
            startMonitoringService()
        }
    }

    fun stopMonitoring() {
        context.startService(
            Intent(context, BatteryMonitorService::class.java)
                .setAction(BatteryMonitorService.ACTION_STOP)
        )
        monitoring = false
    }

    LaunchedEffect(context) {
        if (settings.autoStartOnPower) PowerAutoStart.schedule(context)
        val lifecycleOwner = context as? LifecycleOwner ?: return@LaunchedEffect
        var lastObservedCyclesRefreshAt = 0L
        var lastDashboardSnapshotRefreshAt = 0L
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (BatteryAlertSettings.designCapacityMah(context) == null) {
                val detected = withContext(Dispatchers.IO) { BatteryCapacityProvider.getBatteryCapacityMah(context) }
                if (detected != null && BatteryAlertSettings.designCapacityMah(context) == null) {
                    BatteryAlertSettings.setDesignCapacityMah(context, detected)
                    designCapacityText = detected.toString()
                }
            }
            // Live telemetry refreshes quickly; database-backed history is refreshed less often
            // to keep scrolling and animations smooth without repeatedly opening SQLite.
            while (true) {
                reading = withContext(Dispatchers.IO) { readCurrentBattery(context) }
                val now = System.currentTimeMillis()
                if (now - lastDashboardSnapshotRefreshAt >= DASHBOARD_SNAPSHOT_INTERVAL_MS) {
                    val windowStart = now - 15L * 60L * 1_000L
                    val refreshObservedCycles = now - lastObservedCyclesRefreshAt >= 60_000L
                    val data = withContext(Dispatchers.IO) {
                        BatteryStore(context).use { store ->
                            DashboardSnapshot(
                                sessions = store.recentSessions(100),
                                capacity = store.estimatedCapacityMah(reading),
                                latestReading = store.latestReading(),
                                sessionReadings = store.currentSessionReadings(),
                                graphReadings = store.recentReadingsSince(windowStart),
                                observedDischargeCycles = if (refreshObservedCycles) store.observedDischargeCycles() else null
                            )
                        }
                    }
                    sessions = data.sessions
                    idleSessions = withContext(Dispatchers.IO) { IdleDrainTracker(context).load() }
                    estimatedCapacity = data.capacity
                    if (reading == null) reading = data.latestReading
                    sessionReadings = data.sessionReadings
                    graphReadings = data.graphReadings
                    data.observedDischargeCycles?.let {
                        observedDischargeCycles = it
                        lastObservedCyclesRefreshAt = now
                    }
                    lastDashboardSnapshotRefreshAt = now
                }
                monitoring = BatteryAlertSettings.isMonitoringEnabled(context)
                notificationPermissionGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                delay(DASHBOARD_TELEMETRY_INTERVAL_MS)
            }
        }
    }

    PremiumDoctorTheme {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = { if (!pipMode && !nightClockMode) DoctorTopBar(selected.title) },
            bottomBar = {
                if (!pipMode && !nightClockMode) DoctorNavigationBar(selected) { screen ->
                    selected = screen
                    uiStatePreferences.edit().putString("last_screen", screen.name).apply()
                }
            }
        ) { padding ->
            if (nightClockMode) {
                NightClockScreen(reading, onExitNightClock, Modifier.padding(padding))
            } else Column(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.background, Color(0xFF101A14))))
                    .then(if (pipMode) Modifier else Modifier.verticalScroll(screenScrollState))
                    .padding(if (pipMode) 8.dp else 20.dp),
                verticalArrangement = Arrangement.spacedBy(if (pipMode) 4.dp else 16.dp)
            ) {
                if (pipMode) {
                    PictureInPictureBatteryOverlay(reading)
                } else when (selected) {
                    Screen.CHARGE -> ChargeScreen(
                        reading,
                        BatteryDiagnostics.effectiveCapacityMah(estimatedCapacity?.capacityMah, settings.dualCellEnabled),
                        sessionReadings = sessionReadings,
                        graphReadings = graphReadings,
                        highTemperatureLimitC = settings.highTemperatureC,
                        onEnterPip = onEnterPip,
                        onEnterNightClock = onEnterNightClock
                    )
                    Screen.HEALTH -> HealthScreen(
                        estimate = estimatedCapacity,
                        designCapacityText = designCapacityText,
                        onDesignCapacityChange = {
                            designCapacityText = it
                            designCapacityError = false
                        },
                        onSaveDesignCapacity = {
                            val value = designCapacityText.toIntOrNull()
                            if (value != null && value in 500..20_000) {
                                BatteryAlertSettings.setDesignCapacityMah(context, value)
                                designCapacityError = false
                            } else {
                                designCapacityError = true
                            }
                        },
                        designCapacityError = designCapacityError,
                        sessions = sessions,
                        dualCellEnabled = settings.dualCellEnabled,
                        onDualCellChange = { saveSettings(settings.copy(dualCellEnabled = it)) },
                        observedDischargeCycles = observedDischargeCycles,
                        hardwareCycleCount = reading?.hardwareCycleCount,
                        hardwareFullCapacityMah = reading?.hardwareFullCapacityMah,
                        hardwareDesignCapacityMah = reading?.hardwareDesignCapacityMah,
                        onSharePassport = {
                            val passportCapacity = BatteryDiagnostics.effectiveCapacityMah(
                                estimatedCapacity?.capacityMah,
                                settings.dualCellEnabled
                            )
                            val passportDesign = BatteryDiagnostics.effectiveCapacityMah(
                                designCapacityText.toIntOrNull()?.toDouble(),
                                settings.dualCellEnabled
                            )?.toInt()
                            val recordedCycles = sessions.takeIf { it.isNotEmpty() }?.sumOf { it.usedCycles }
                            val peakTemperature = sessions.mapNotNull { it.maxTemperatureC?.toDouble() }
                                .maxOrNull() ?: reading?.temperatureC?.toDouble()
                            BatteryPassportExporter.share(
                                context,
                                BatteryPassportData(
                                    deviceModel = Build.MODEL,
                                    checkedAtMillis = System.currentTimeMillis(),
                                    designCapacityMah = passportDesign,
                                    estimatedCapacityMah = passportCapacity,
                                    healthPercent = BatteryHealthCalculator.healthPercent(
                                        passportCapacity,
                                        passportDesign
                                    ),
                                    recordedCycles = recordedCycles,
                                    peakTemperatureC = peakTemperature
                                )
                            )
                        }
                    )
                    Screen.CONTROL -> ControlScreen(
                        monitoring = monitoring,
                        settings = settings,
                        notificationPermissionGranted = notificationPermissionGranted,
                        notificationSettingsRequired = notificationSettingsRequired,
                        onOpenNotificationSettings = {
                            context.startActivity(
                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            )
                        },
                        batteryOptimizationIgnored = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                            context.getSystemService(PowerManager::class.java)
                                ?.isIgnoringBatteryOptimizations(context.packageName) == true,
                        onOpenBatteryOptimization = {
                            val request = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                                .setData(Uri.parse("package:" + context.packageName))
                            runCatching { context.startActivity(request) }.onFailure {
                                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                            }
                        },
                        onStart = { requestMonitoringStart() },
                        onStop = { stopMonitoring() },
                        onSettingsChange = { saveSettings(it) },
                        onExportBackup = { exportBackupLauncher.launch("doctor-akb-backup.json") },
                        onImportBackup = { importBackupLauncher.launch(arrayOf("application/json", "text/json")) },
                        backupMessage = backupMessage,
                        onShareDiagnostics = {
                            val report = BatteryDiagnosticReport.build(context, reading, settings, monitoring)
                            BatteryDiagnosticReport.share(context, report)
                        }
                    )
                    Screen.HISTORY -> HistoryScreen(
                        sessions, idleSessions, cableRecords, usbTesterRecords,
                        onDeleteCableTest = { cableRecords = cableRepository.delete(it) },
                        onSaveCableTest = { cableRecords = cableRepository.save(it) },
                        onSaveUsbTester = { usbTesterRecords = cableRepository.saveUsbMeasurement(it) },
                        onDeleteUsbTester = { usbTesterRecords = cableRepository.deleteUsbMeasurement(it) }
                    )
                }
            }
        }
        if (onboardingStep >= 0 && !pipMode && !nightClockMode) {
            AlertDialog(
                onDismissRequest = {
                    context.getSharedPreferences("doctor_akb_settings", Context.MODE_PRIVATE).edit().putBoolean("onboarding_completed", true).apply()
                    onboardingStep = -1
                },
                title = { Text(when (onboardingStep) { 0 -> "Точный контроль зарядки и износа"; 1 -> "Разрешение для работы в фоне"; else -> "Укажите проектную ёмкость" }) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        when (onboardingStep) {
                            0 -> Text("Приложение рассчитывает ток и мощность по телеметрии самой батареи, оценивает сессии и предупреждает о перегреве. Показатели зависят от доступности датчиков устройства.")
                            1 -> {
                                Text("Чтобы система реже ограничивала запись сессий, разрешите приложению работу без оптимизации батареи. На некоторых устройствах дополнительно нужны настройки автозапуска производителя.")
                                TextButton(onClick = {
                                    val request = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).setData(Uri.parse("package:" + context.packageName))
                                    runCatching { context.startActivity(request) }.onFailure { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                                }) { Text("Открыть настройки батареи") }
                            }
                            else -> {
                                Text("Введите ёмкость из характеристик телефона или оставьте автоматически определённое значение. Это улучшает оценку здоровья АКБ.")
                                OutlinedTextField(value = designCapacityText, onValueChange = { designCapacityText = it.filter(Char::isDigit).take(5) }, label = { Text("Проектная ёмкость, мА·ч") }, singleLine = true)
                            }
                        }
                        Text("Шаг " + (onboardingStep + 1) + " из 3", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        if (onboardingStep == 2) designCapacityText.toIntOrNull()?.takeIf { it in 500..20_000 }?.let { BatteryAlertSettings.setDesignCapacityMah(context, it) }
                        if (onboardingStep < 2) onboardingStep += 1 else {
                            context.getSharedPreferences("doctor_akb_settings", Context.MODE_PRIVATE).edit().putBoolean("onboarding_completed", true).apply()
                            onboardingStep = -1
                        }
                    }) { Text(if (onboardingStep == 2) "Готово" else "Далее") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        context.getSharedPreferences("doctor_akb_settings", Context.MODE_PRIVATE).edit().putBoolean("onboarding_completed", true).apply()
                        onboardingStep = -1
                    }) { Text("Пропустить") }
                }
            )
        }
    }
}

@Composable
private fun ChargeScreen(
    reading: BatteryReading?,
    estimatedCapacityMah: Double?,
    sessionReadings: List<BatteryReading>,
    graphReadings: List<BatteryReading>,
    highTemperatureLimitC: Int = 45,
    onEnterPip: () -> Unit,
    onEnterNightClock: () -> Unit
) {
    val percent = reading?.percent
    BatteryHeroCard(percent = percent, charging = reading?.charging == true)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onEnterPip, modifier = Modifier.weight(1f)) { Text("Открыть мини-окно PiP", maxLines = 2, textAlign = TextAlign.Center) }
            Button(onClick = onEnterNightClock, modifier = Modifier.weight(1f)) { Text("Ночные часы (OLED)", maxLines = 2, textAlign = TextAlign.Center) }
        }
    }

    val current = reading?.normalizedCurrentMilliAmps?.takeIf { it.isFinite() && kotlin.math.abs(it) >= 1.0 }
    val power = reading?.signedPowerWatts?.takeIf { it.isFinite() }
    val temperature = reading?.temperatureC?.toDouble()?.takeIf { it.isFinite() }
    val temperatureColor = when {
        temperature == null -> MaterialTheme.colorScheme.onSurface
        temperature >= highTemperatureLimitC -> MaterialTheme.colorScheme.error
        temperature >= highTemperatureLimitC - 5 -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.onSurface
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Ток батареи", BatteryFormatters.current(current, signed = true),
                if (current != null && current > 0) Color(0xFF63C98A) else if (current != null) Color(0xFFFFB36B) else MaterialTheme.colorScheme.onSurface,
                Modifier.weight(1f))
            MetricTile("Мощность", BatteryFormatters.power(power, signed = true), MaterialTheme.colorScheme.primary,
                Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Напряжение", BatteryFormatters.voltage(reading?.voltageMilliVolts), MaterialTheme.colorScheme.onSurface,
                Modifier.weight(1f))
            MetricTile("Температура АКБ", BatteryFormatters.temperature(temperature), temperatureColor,
                Modifier.weight(1f))
        }
    }

    val status = when {
        reading == null -> "Нет данных от системы"
        reading.status == BatteryManager.BATTERY_STATUS_FULL -> "Полностью заряжен"
        reading.charging -> "Идёт зарядка"
        reading.plugged -> "Подключено питание"
        else -> "Разряжается"
    }
    val chargerKind = reading?.let { BatteryHealthAndHistoryLogic.chargerKind(it).label } ?: "Нет данных"
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Сводка состояния", style = MaterialTheme.typography.titleMedium)
            SummaryRow("Состояние", status)
            HorizontalDivider()
            SummaryRow("Источник питания", reading?.chargerTypeLabel ?: "Нет данных")
            HorizontalDivider()
            SummaryRow("Тип подключения", chargerKind)
            HorizontalDivider()
            SummaryRow("Состояние батареи", reading?.batteryHealthLabel ?: "Нет данных")
            reading?.technology?.takeIf { it.isNotBlank() }?.let {
                HorizontalDivider()
                SummaryRow("Химия", it)
            }
        }
    }

    if (reading?.status == BatteryManager.BATTERY_STATUS_DISCHARGING && current == null) {
        Text(
            "Контроллер АКБ не передаёт ток в режиме разряда — подключите зарядное устройство.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.secondary
        )
    }
    BatteryMetricHelpSection()
    ChargingAndHealthDetails(
        reading = reading,
        sessionReadings = sessionReadings,
        graphReadings = graphReadings,
        estimatedCapacityMah = estimatedCapacityMah
    )
    if (reading?.plugType == BatteryManager.BATTERY_PLUGGED_USB) {
        Text(
            "Система определяет подключение как USB. Если ожидалась зарядка от сетевого адаптера, проверьте кабель, разъём и блок питания.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.secondary
        )
    }
    Text(
        "Ток и мощность вычисляются по телеметрии самой батареи, если устройство её предоставляет. Это не измерение мощности USB-входа зарядного устройства.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.secondary
    )
}

@Composable
private fun MetricTile(title: String, value: String, valueColor: Color, modifier: Modifier = Modifier) {
    ElevatedCard(modifier) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
            AnimatedContent(targetState = value, label = "metric-value") { displayedValue ->
                Text(displayedValue, style = MaterialTheme.typography.titleMedium, color = valueColor, maxLines = 2, overflow = TextOverflow.Clip)
            }
        }
    }
}

@Composable
private const val DASHBOARD_TELEMETRY_INTERVAL_MS = 2_000L
private const val DASHBOARD_SNAPSHOT_INTERVAL_MS = 10_000L

@Composable
private fun SummaryRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End,
            modifier = Modifier.weight(1.2f))
    }
}

@Composable
private fun ControlScreen(
    monitoring: Boolean,
    settings: BatteryAlertSettings,
    notificationPermissionGranted: Boolean,
    notificationSettingsRequired: Boolean,
    onOpenNotificationSettings: () -> Unit,
    batteryOptimizationIgnored: Boolean,
    onOpenBatteryOptimization: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onSettingsChange: (BatteryAlertSettings) -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    backupMessage: String?,
    onShareDiagnostics: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Контроль и уведомления", style = MaterialTheme.typography.headlineSmall)
        PremiumSectionCard(
            title = "Диагностический отчёт",
            subtitle = "Сводка технических параметров устройства и доступности датчиков. Отчёт формируется локально и передаётся только после вашего нажатия."
        ) {
            Button(onClick = onShareDiagnostics, modifier = Modifier.fillMaxWidth()) {
                Text("Поделиться диагностическим отчётом")
            }
        }
        PremiumSectionCard(
            title = "Резервная копия",
            subtitle = "Экспорт и восстановление истории, измерений и настроек в JSON (до 20 000 замеров и 2 000 сессий). Импорт заменяет текущие локальные данные."
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onExportBackup, modifier = Modifier.weight(1f)) { Text("Экспорт JSON") }
                Button(onClick = onImportBackup, modifier = Modifier.weight(1f)) { Text("Импорт JSON") }
            }
            backupMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary) }
        }
        PremiumSectionCard(
            title = "Фоновый мониторинг",
            subtitle = if (monitoring) "Мониторинг сейчас активен. Измерения сохраняются локально." else "Мониторинг остановлен. Запустите его, чтобы записывать сессии и получать оповещения."
        ) {
            Button(onClick = if (monitoring) onStop else onStart, modifier = Modifier.fillMaxWidth()) {
                Text(if (monitoring) "Остановить мониторинг" else "Запустить мониторинг")
            }
            if (!notificationPermissionGranted) {
                Text("Для уведомлений фонового мониторинга требуется разрешение Android 13 и новее.",
                    color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)
                if (notificationSettingsRequired) {
                    Button(onClick = onOpenNotificationSettings, modifier = Modifier.fillMaxWidth()) {
                        Text("Открыть настройки уведомлений")
                    }
                }
            }
        }
        PremiumSectionCard(
            title = "Точность измерений",
            subtitle = "Настройки интерпретации тока и поведения приложения в фоне."
        ) {
            Text("Единицы показаний датчика. Авто — прежняя эвристика; выберите мА или мкА, если известна особенность прошивки.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(CurrentUnit.AUTO to "Авто", CurrentUnit.MILLIAMPS to "мА",
                    CurrentUnit.MICROAMPS to "мкА", CurrentUnit.DIVIDE_BY_TEN to "÷10").forEach { (unit, label) ->
                    Button(
                        onClick = { onSettingsChange(settings.copy(currentUnit = unit)) },
                        enabled = settings.currentUnit != unit,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f)
                    ) { Text(label, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip) }
                }
            }
            ManufacturerProfileSelector(
                selectedProfile = settings.manufacturerProfile,
                onProfileSelected = { onSettingsChange(settings.copy(manufacturerProfile = it)) }
            )
            AlertSwitch("Автостарт при подключении зарядки", settings.autoStartOnPower) {
                onSettingsChange(settings.copy(autoStartOnPower = it))
            }
            Text("Запускать мониторинг при подключении питания. Если он запущен автоматически, остановить через 1 минуту после отключения. Ручной запуск продолжает мониторинг после отключения зарядки. Требуется разрешение на уведомления.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
            AlertSwitch("Инвертировать знак тока", settings.invertCurrentSign) {
                onSettingsChange(settings.copy(invertCurrentSign = it))
            }
            Text("Знак в автоматическом режиме определяется по статусу батареи; инверсия нужна только для OEM-прошивок с обратной полярностью.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
            BatteryOptimizationCard(ignoringOptimizations = batteryOptimizationIgnored, onOpenSettings = onOpenBatteryOptimization)
        }
        PremiumSectionCard(
            title = "Пороги оповещений",
            subtitle = "Выберите, при каких условиях приложение должно предупреждать вас. Уведомления без мелодии, голос — по отдельной настройке."
        ) {
            AlertSwitch("Низкий уровень заряда", settings.lowBatteryEnabled) {
                onSettingsChange(settings.copy(lowBatteryEnabled = it))
            }
            Text("Оповещать при заряде " + settings.lowBatteryPercent + "% или ниже")
            Slider(value = settings.lowBatteryPercent.toFloat(),
                onValueChange = { onSettingsChange(settings.copy(lowBatteryPercent = it.toInt())) },
                valueRange = 5f..50f, steps = 44, enabled = settings.lowBatteryEnabled)
            AlertSwitch("Предел зарядки", settings.highChargeEnabled) {
                onSettingsChange(settings.copy(highChargeEnabled = it))
            }
            Text("Оповещать при достижении " + settings.highChargePercent + "%")
            Slider(value = settings.highChargePercent.toFloat(),
                onValueChange = { onSettingsChange(settings.copy(highChargePercent = it.toInt())) },
                valueRange = 50f..100f, steps = 49, enabled = settings.highChargeEnabled)
            AlertSwitch("Высокая температура", settings.highTemperatureEnabled) {
                onSettingsChange(settings.copy(highTemperatureEnabled = it))
            }
            Text("Оповещать от " + settings.highTemperatureC + " °C")
            Slider(value = settings.highTemperatureC.toFloat(),
                onValueChange = { onSettingsChange(settings.copy(highTemperatureC = it.toInt())) },
                valueRange = 35f..60f, steps = 24, enabled = settings.highTemperatureEnabled)
            AlertSwitch("Полная зарядка", settings.fullChargeEnabled) {
                onSettingsChange(settings.copy(fullChargeEnabled = it))
            }
            AlertSwitch("Голосовые оповещения", settings.voiceAlertsEnabled) {
                onSettingsChange(settings.copy(voiceAlertsEnabled = it))
            }
            Text("Русская речь при достижении установленного предела заряда (по умолчанию 80%) и при перегреве. Работает, когда включён мониторинг и доступны голосовые данные русского языка.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
        }
    }
}

@Composable
internal fun AlertSwitch(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(title, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

internal fun readCurrentBattery(context: Context): BatteryReading? {
    val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
    val manager = context.getSystemService(BatteryManager::class.java) ?: return null
    val settings = BatteryAlertSettings.load(context)
    return KernelAndBatteryReader.read(
        context = context,
        manager = manager,
        intent = intent,
        settings = settings
    )
}

internal fun formatCycles(value: Double): String = BatteryFormatters.number(value, 2)

private fun formatDuration(minutes: Long): String {
    val hours = minutes / 60
    val remainder = minutes % 60
    return if (hours > 0) "$hours ч $remainder мин" else "$remainder мин"
}

internal fun formatTime(timestamp: Long): String =
    SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(timestamp))


