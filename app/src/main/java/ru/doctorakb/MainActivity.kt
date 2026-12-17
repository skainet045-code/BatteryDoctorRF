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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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

private enum class Screen(val title: String) {
    CHARGE("Зарядка"),
    HEALTH("Здоровье АКБ"),
    CONTROL("Контроль"),
    HISTORY("История")
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun DoctorApp(pipMode: Boolean, nightClockMode: Boolean, onEnterPip: () -> Unit, onEnterNightClock: () -> Unit, onExitNightClock: () -> Unit) {
    val context = LocalContext.current
    var selected by remember { mutableStateOf(Screen.CHARGE) }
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
        settings = next
        next.save(context)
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
        BatteryAlertSettings.setMonitoringEnabled(context, false)
        monitoring = false
    }

    LaunchedEffect(context) {
        var lastObservedCyclesRefreshAt = 0L
        if (BatteryAlertSettings.designCapacityMah(context) == null) {
            val detected = withContext(Dispatchers.IO) { BatteryCapacityProvider.getBatteryCapacityMah(context) }
            if (detected != null && BatteryAlertSettings.designCapacityMah(context) == null) {
                BatteryAlertSettings.setDesignCapacityMah(context, detected)
                designCapacityText = detected.toString()
            }
        }
        while (true) {
            reading = withContext(Dispatchers.IO) { readCurrentBattery(context) }
            val windowStart = System.currentTimeMillis() - 15L * 60L * 1_000L
            val refreshObservedCycles = System.currentTimeMillis() - lastObservedCyclesRefreshAt >= 60_000L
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
                lastObservedCyclesRefreshAt = System.currentTimeMillis()
            }
            monitoring = BatteryAlertSettings.isMonitoringEnabled(context)
            notificationPermissionGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            delay(5_000)
        }
    }

    MaterialTheme(colorScheme = darkColorScheme()) {
        Scaffold(
            topBar = { if (!pipMode && !nightClockMode) TopAppBar(title = { Text("Доктор АКБ и Зарядки") }) },
            bottomBar = {
                if (!pipMode && !nightClockMode) NavigationBar {
                    Screen.entries.forEach { screen ->
                        NavigationBarItem(
                            selected = selected == screen,
                            onClick = { selected = screen },
                            icon = {
                                Icon(
                                    imageVector = when (screen) {
                                        Screen.CHARGE -> Icons.Default.Bolt
                                        Screen.HEALTH -> Icons.Default.Favorite
                                        Screen.CONTROL -> Icons.Default.Tune
                                        Screen.HISTORY -> Icons.Default.History
                                    },
                                    contentDescription = screen.title
                                )
                            },
                            label = { Text(screen.title) }
                        )
                    }
                }
            }
        ) { padding ->
            if (nightClockMode) {
                NightClockScreen(reading, onExitNightClock, Modifier.padding(padding))
            } else Column(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .then(if (pipMode) Modifier else Modifier.verticalScroll(rememberScrollState()))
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
                        hardwareDesignCapacityMah = reading?.hardwareDesignCapacityMah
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
                            screenScope.launch {
                                val (history, sessionHistory) = withContext(Dispatchers.IO) {
                                    BatteryStore(context).use { store ->
                                        val since = System.currentTimeMillis() - 24L * 60L * 60L * 1_000L
                                        store.recentReadingsSince(since, 1_800) to store.recentSessions(100)
                                    }
                                }
                                val report = BatteryDiagnosticReport.build(
                                    context, reading, settings, monitoring, history, sessionHistory
                                )
                                BatteryDiagnosticReport.share(context, report)
                            }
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
    }
}

@Composable
private fun ChargeScreen(
    reading: BatteryReading?,
    estimatedCapacityMah: Double?,
    sessionReadings: List<BatteryReading>,
    graphReadings: List<BatteryReading>,
    onEnterPip: () -> Unit,
    onEnterNightClock: () -> Unit
) {
    val percent = reading?.percent
    Text("Текущий заряд", style = MaterialTheme.typography.titleLarge)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        Button(onClick = onEnterPip) { Text("Открыть мини-окно PiP") }
        Button(onClick = onEnterNightClock) { Text("Ночные часы (OLED)") }
    }
    Text(
        text = if (percent == null) "Нет данных" else percent.toString() + "%",
        style = MaterialTheme.typography.displayLarge,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold
    )
    LinearProgressIndicator(
        progress = { (percent ?: 0) / 100f },
        modifier = Modifier.fillMaxWidth()
    )
    val status = when {
        reading == null -> "Нет данных от системы"
        reading.status == BatteryManager.BATTERY_STATUS_FULL -> "Полностью заряжен"
        reading.charging -> "Идёт зарядка"
        reading.plugged -> "Подключено питание"
        else -> "Разряжается"
    }
    InfoCard("Состояние", status)
    InfoCard("Источник питания", reading?.chargerTypeLabel ?: "Нет данных")
    InfoCard("Состояние батареи", reading?.batteryHealthLabel ?: "Нет данных")
    reading?.technology?.let { InfoCard("Химия / технология", it) }
    val currentMa = reading?.normalizedCurrentMilliAmps?.takeIf { kotlin.math.abs(it) >= 1.0 }
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ChargeMetricCard(
            "Ток батареи",
            currentMa?.let { String.format(Locale.getDefault(), "%+.0f мА", it) } ?: "Нет достоверного тока",
            Modifier.weight(1f)
        )
        ChargeMetricCard(
            "Мощность АКБ",
            reading?.signedPowerWatts?.let { String.format(Locale.getDefault(), "%+.2f Вт", it) }
                ?: "Нет достоверного показания",
            Modifier.weight(1f)
        )
    }
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ChargeMetricCard(
            "Напряжение",
            reading?.voltageMilliVolts?.let { String.format(Locale.getDefault(), "%.3f В", it / 1_000.0) }
                ?: "Нет данных",
            Modifier.weight(1f)
        )
        ChargeMetricCard(
            "Температура",
            reading?.temperatureC?.let { String.format(Locale.getDefault(), "%.1f °C", it) } ?: "Нет данных",
            Modifier.weight(1f)
        )
    }
    BatteryMetricHelpSection()
    if (reading?.status == BatteryManager.BATTERY_STATUS_DISCHARGING &&
        currentMa == null
    ) {
        Text(
            "Контроллер АКБ не передаёт ток в режиме разряда — подключите зарядное устройство.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.secondary
        )
    }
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
        "Ток и мощность вычисляются по телеметрии самой батареи, если устройство её предоставляет. " +
            "Это не измерение мощности USB-входа зарядного устройства.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.secondary
    )
}

@Composable
private fun ChargeMetricCard(title: String, value: String, modifier: Modifier = Modifier) {
    ElevatedCard(modifier) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.secondary, maxLines = 1, softWrap = false)
            Text(value, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
                overflow = TextOverflow.Ellipsis)
        }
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
    Text("Контроль и уведомления", style = MaterialTheme.typography.headlineSmall)
    Text("Диагностический отчёт", style = MaterialTheme.typography.titleLarge)
    Text(
        "Сводка технических параметров устройства и доступности датчиков. Отчёт формируется локально и передаётся только после вашего нажатия.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.secondary
    )
    Button(onClick = onShareDiagnostics) { Text("Поделиться диагностическим отчётом") }
    Text("Резервная копия", style = MaterialTheme.typography.titleLarge)
    Text(
        "Экспорт и восстановление истории, измерений и настроек в JSON (до 20 000 замеров и 2 000 сессий). Импорт заменяет текущие локальные данные.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.secondary
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onExportBackup) { Text("Экспорт JSON") }
        Button(onClick = onImportBackup) { Text("Импорт JSON") }
    }
    backupMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary) }
    InfoCard("Мониторинг", if (monitoring) "Активен" else "Остановлен")
    Button(onClick = if (monitoring) onStop else onStart) {
        Text(if (monitoring) "Остановить мониторинг" else "Запустить мониторинг")
    }
    if (!notificationPermissionGranted) {
        Text(
            "Для уведомлений фонового мониторинга требуется разрешение Android 13 и новее.",
            color = MaterialTheme.colorScheme.secondary,
            style = MaterialTheme.typography.bodySmall
        )
        if (notificationSettingsRequired) {
            Button(onClick = onOpenNotificationSettings) { Text("Открыть настройки уведомлений") }
        }
    }
    Spacer(Modifier.height(4.dp))
    Text("Ток батареи", style = MaterialTheme.typography.titleLarge)
    Text(
        "Единицы показаний датчика. Авто — прежняя эвристика; выберите мА или мкА, если известна особенность прошивки.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.secondary
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Button(onClick = { onSettingsChange(settings.copy(currentUnit = CurrentUnit.AUTO)) },
            enabled = settings.currentUnit != CurrentUnit.AUTO, modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
        ) { Text("Авто", maxLines = 1, softWrap = false) }
        Button(onClick = { onSettingsChange(settings.copy(currentUnit = CurrentUnit.MILLIAMPS)) },
            enabled = settings.currentUnit != CurrentUnit.MILLIAMPS, modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
        ) { Text("мА", maxLines = 1, softWrap = false) }
        Button(onClick = { onSettingsChange(settings.copy(currentUnit = CurrentUnit.MICROAMPS)) },
            enabled = settings.currentUnit != CurrentUnit.MICROAMPS, modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
        ) { Text("мкА", maxLines = 1, softWrap = false) }
        Button(onClick = { onSettingsChange(settings.copy(currentUnit = CurrentUnit.DIVIDE_BY_TEN)) },
            enabled = settings.currentUnit != CurrentUnit.DIVIDE_BY_TEN, modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
        ) { Text("÷10", maxLines = 1, softWrap = false) }
    }
    ManufacturerProfileSelector(
        selectedProfile = settings.manufacturerProfile,
        onProfileSelected = { onSettingsChange(settings.copy(manufacturerProfile = it)) }
    )
    AlertSwitch("Инвертировать знак тока", settings.invertCurrentSign) {
        onSettingsChange(settings.copy(invertCurrentSign = it))
    }
    AlertSwitch("Экран тревоги со звуком", settings.alarmScreenEnabled) {
        onSettingsChange(settings.copy(alarmScreenEnabled = it))
    }
    Text(
        "Знак в автоматическом режиме определяется по статусу батареи; инверсия нужна только для OEM-прошивок с обратной полярностью.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.secondary
    )
    BatteryOptimizationCard(
        ignoringOptimizations = batteryOptimizationIgnored,
        onOpenSettings = onOpenBatteryOptimization
    )
    Text("Пороги оповещений", style = MaterialTheme.typography.titleLarge)
    AlertSwitch("Низкий уровень заряда", settings.lowBatteryEnabled) {
        onSettingsChange(settings.copy(lowBatteryEnabled = it))
    }
    Text("Оповещать при заряде " + settings.lowBatteryPercent + "% или ниже")
    Slider(value = settings.lowBatteryPercent.toFloat(),
        onValueChange = { onSettingsChange(settings.copy(lowBatteryPercent = it.toInt())) },
        valueRange = 5f..50f, steps = 0, enabled = settings.lowBatteryEnabled)
    AlertSwitch("Предел зарядки", settings.highChargeEnabled) {
        onSettingsChange(settings.copy(highChargeEnabled = it))
    }
    Text("Оповещать при достижении " + settings.highChargePercent + "%")
    Slider(value = settings.highChargePercent.toFloat(),
        onValueChange = { onSettingsChange(settings.copy(highChargePercent = it.toInt())) },
        valueRange = 50f..100f, steps = 0, enabled = settings.highChargeEnabled)
    AlertSwitch("Высокая температура", settings.highTemperatureEnabled) {
        onSettingsChange(settings.copy(highTemperatureEnabled = it))
    }
    Text("Оповещать от " + settings.highTemperatureC + " °C")
    Slider(value = settings.highTemperatureC.toFloat(),
        onValueChange = { onSettingsChange(settings.copy(highTemperatureC = it.toInt())) },
        valueRange = 35f..60f, steps = 0, enabled = settings.highTemperatureEnabled)
    AlertSwitch("Полная зарядка", settings.fullChargeEnabled) {
        onSettingsChange(settings.copy(fullChargeEnabled = it))
    }
    AlertSwitch("Голосовые оповещения", settings.voiceAlertsEnabled) {
        onSettingsChange(settings.copy(voiceAlertsEnabled = it))
    }
    Text(
        "Русская речь при достижении установленного предела заряда (по умолчанию 80%) и при перегреве. Работает, когда включён мониторинг и доступны голосовые данные русского языка.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary
    )
    Text(
        "Мониторинг запускается пользователем и показывает постоянное уведомление. Сбор и хранение измерений выполняются локально.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary
    )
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

internal fun formatCycles(value: Double): String = String.format(Locale.US, "%.2f", value)

private fun formatDuration(minutes: Long): String {
    val hours = minutes / 60
    val remainder = minutes % 60
    return if (hours > 0) "$hours ч $remainder мин" else "$remainder мин"
}

internal fun formatTime(timestamp: Long): String =
    SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(timestamp))


