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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private var pipMode by mutableStateOf(false)
    private var nightClockMode by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val recovery = runCatching { AppBackupManager(applicationContext).recoverInterruptedImport() }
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
    var reading by remember { mutableStateOf(readCurrentBattery(context)) }
    var sessions by remember { mutableStateOf(emptyList<ChargeSession>()) }
    var idleSessions by remember { mutableStateOf(emptyList<IdleDrainSession>()) }
    var estimatedCapacity by remember { mutableStateOf<Double?>(null) }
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
        reading = readCurrentBattery(context)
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
        if (BatteryAlertSettings.designCapacityMah(context) == null) {
            val detected = withContext(Dispatchers.IO) { BatteryCapacityProvider.getBatteryCapacityMah(context) }
            if (detected != null && BatteryAlertSettings.designCapacityMah(context) == null) {
                BatteryAlertSettings.setDesignCapacityMah(context, detected)
                designCapacityText = detected.toString()
            }
        }
        while (true) {
            reading = readCurrentBattery(context)
            val data = withContext(Dispatchers.IO) {
                BatteryStore(context).use { store ->
                    Triple(store.recentSessions(100), store.estimatedCapacityMah(), store.latestReading())
                }
            }
            sessions = data.first
            idleSessions = withContext(Dispatchers.IO) { IdleDrainTracker(context).load() }
            estimatedCapacity = data.second
            if (reading == null) reading = data.third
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
                        BatteryDiagnostics.effectiveCapacityMah(estimatedCapacity, settings.dualCellEnabled),
                        onEnterPip = onEnterPip,
                        onEnterNightClock = onEnterNightClock
                    )
                    Screen.HEALTH -> HealthScreen(
                        estimatedCapacity = estimatedCapacity,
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
                        onDualCellChange = { saveSettings(settings.copy(dualCellEnabled = it)) }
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
                        onStart = { requestMonitoringStart() },
                        onStop = { stopMonitoring() },
                        onSettingsChange = { saveSettings(it) },
                        onExportBackup = { exportBackupLauncher.launch("doctor-akb-backup.json") },
                        onImportBackup = { importBackupLauncher.launch(arrayOf("application/json", "text/json")) },
                        backupMessage = backupMessage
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
private fun PictureInPictureBatteryOverlay(reading: BatteryReading?) {
    val percent = reading?.percent?.let { "$it%" } ?: "—"
    val temperature = reading?.temperatureC
        ?.let { String.format(Locale.getDefault(), "%.1f°C", it) } ?: "—"
    val power = reading?.powerWatts
        ?.let { String.format(Locale.getDefault(), "%.1f Вт", it) } ?: "—"
    Row(
        modifier = Modifier.fillMaxSize().background(Color.Black)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        @Composable
        fun Metric(label: String, value: String, modifier: Modifier = Modifier) {
            Column(modifier = modifier, verticalArrangement = Arrangement.Center) {
                Text(label, fontSize = 10.sp, color = Color.LightGray,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                Text(value, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
        }
        Metric("Заряд", percent, Modifier.weight(1f))
        Metric("Темп.", temperature, Modifier.weight(1f))
        Metric("Мощность", power, Modifier.weight(1.15f))
    }
}

@Composable
private fun ChargeScreen(
    reading: BatteryReading?,
    estimatedCapacityMah: Double?,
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
    InfoCard("Температура АКБ", reading?.temperatureC?.toString()?.plus(" °C") ?: "Нет данных")
    InfoCard("Напряжение батареи", reading?.voltageMilliVolts?.toString()?.plus(" мВ") ?: "Нет данных")
    val currentMa = reading?.normalizedCurrentMilliAmps
    InfoCard("Ток батареи", currentMa?.let { String.format(Locale.getDefault(), "%.0f мА", it) } ?: "Нет данных")
    InfoCard(
        "Мощность на стороне АКБ",
        reading?.powerWatts?.let { String.format(Locale.getDefault(), "%.2f Вт", it) }
            ?: "Нет достоверного показания"
    )
    if (reading?.status == BatteryManager.BATTERY_STATUS_DISCHARGING &&
        reading.normalizedCurrentMilliAmps == null
    ) {
        Text(
            "Контроллер АКБ не передаёт ток в режиме разряда — подключите зарядное устройство.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.secondary
        )
    }
    val minutesTo80 = BatteryDiagnostics.minutesToTarget(percent, 80, estimatedCapacityMah, currentMa)
    val minutesTo100 = BatteryDiagnostics.minutesToTarget(percent, 100, estimatedCapacityMah, currentMa)
    InfoCard("До 80%", minutesTo80?.let(::formatDuration) ?: "Недостаточно данных для прогноза")
    InfoCard("До 100%", minutesTo100?.let(::formatDuration) ?: "Недостаточно данных для прогноза")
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
private fun HealthScreen(
    estimatedCapacity: Double?,
    designCapacityText: String,
    onDesignCapacityChange: (String) -> Unit,
    onSaveDesignCapacity: () -> Unit,
    designCapacityError: Boolean,
    sessions: List<ChargeSession>,
    dualCellEnabled: Boolean,
    onDualCellChange: (Boolean) -> Unit
) {
    val effectiveEstimatedCapacity = BatteryDiagnostics.effectiveCapacityMah(estimatedCapacity, dualCellEnabled)
    val effectiveDesignCapacity = BatteryDiagnostics.effectiveCapacityMah(designCapacityText.toIntOrNull()?.toDouble(), dualCellEnabled)?.toInt()
    val health = BatterySessionMath.healthPercent(effectiveEstimatedCapacity, effectiveDesignCapacity)
    Text("Здоровье аккумулятора", style = MaterialTheme.typography.headlineSmall)
    val qualifiedSessions = sessions.count { it.estimatedCapacityMah != null }.coerceAtMost(3)
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Состояние и ресурс АКБ", style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold)
            Text(
                effectiveEstimatedCapacity?.let { "Оценка доступной ёмкости: ${it.toInt()} мА·ч" }
                    ?: "Оценка доступной ёмкости пока недоступна",
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                health?.let { "Относительная проектная ёмкость: $it%" }
                    ?: "Процент ресурса появится после накопления достаточных данных",
                style = MaterialTheme.typography.bodyMedium
            )
            Text("Сессий с оценкой ёмкости: $qualifiedSessions из 3",
                style = MaterialTheme.typography.labelMedium)
            LinearProgressIndicator(
                progress = { qualifiedSessions / 3f },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
    AlertSwitch(
        title = "Двухъячеечная батарея (×2)",
        checked = dualCellEnabled,
        onCheckedChange = onDualCellChange
    )
    Text(
        "Включайте вручную, только если значения счётчика и проектной ёмкости указаны для одной ячейки. Автоопределение не выполняется.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.secondary
    )
    OutlinedTextField(
        value = designCapacityText,
        onValueChange = onDesignCapacityChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Проектная ёмкость, мА·ч") },
        supportingText = {
            Text(if (designCapacityError) "Введите значение от 500 до 20 000 мА·ч" else "Укажите ёмкость из характеристик устройства")
        },
        isError = designCapacityError,
        singleLine = true
    )
    Button(onClick = onSaveDesignCapacity) { Text("Сохранить ёмкость") }
    InfoCard("Использовано циклов (100 последних сессий)", formatCycles(sessions.sumOf { it.usedCycles }))
    InfoCard("Взвешенный износ (100 последних сессий)", formatCycles(sessions.sumOf { it.weightedWear }))
    Text(
        "Значения циклов и износа рассчитываются по диапазонам уровня заряда. Оценка ёмкости — приблизительная " +
            "и доступна только при наличии счётчика заряда в Android; она не является заводской диагностикой.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.secondary
    )
}

@Composable
private fun ControlScreen(
    monitoring: Boolean,
    settings: BatteryAlertSettings,
    notificationPermissionGranted: Boolean,
    notificationSettingsRequired: Boolean,
    onOpenNotificationSettings: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onSettingsChange: (BatteryAlertSettings) -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    backupMessage: String?
) {
    Text("Контроль и уведомления", style = MaterialTheme.typography.headlineSmall)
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
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { onSettingsChange(settings.copy(currentUnit = CurrentUnit.AUTO)) }, enabled = settings.currentUnit != CurrentUnit.AUTO) { Text("Авто") }
        Button(onClick = { onSettingsChange(settings.copy(currentUnit = CurrentUnit.MILLIAMPS)) }, enabled = settings.currentUnit != CurrentUnit.MILLIAMPS) { Text("мА") }
        Button(onClick = { onSettingsChange(settings.copy(currentUnit = CurrentUnit.MICROAMPS)) }, enabled = settings.currentUnit != CurrentUnit.MICROAMPS) { Text("мкА") }
    }
    AlertSwitch("Инвертировать знак тока", settings.invertCurrentSign) {
        onSettingsChange(settings.copy(invertCurrentSign = it))
    }
    Text(
        "Знак в автоматическом режиме определяется по статусу батареи; инверсия нужна только для OEM-прошивок с обратной полярностью.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.secondary
    )
    Text("Пороги оповещений", style = MaterialTheme.typography.titleLarge)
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
private fun CableTestPanel(
    records: List<CableTestRecord>,
    onSave: (CableTestRecord) -> Unit,
    onDelete: (String) -> Unit,
    usbTesterRecords: List<UsbTesterRecord>,
    onSaveUsbTester: (UsbTesterRecord) -> Unit,
    onDeleteUsbTester: (String) -> Unit
) {
    val context = LocalContext.current
    var adapterName by remember { mutableStateOf("") }
    var usbCableName by remember { mutableStateOf("") }
    var usbVoltageText by remember { mutableStateOf("") }
    var usbCurrentText by remember { mutableStateOf("") }
    var usbMeasurementPoint by remember { mutableStateOf(UsbMeasurementPoint.CABLE_END) }
    var usbInputError by remember { mutableStateOf<String?>(null) }
    var usbFormExpanded by remember { mutableStateOf(false) }
    var testName by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    var secondsLeft by remember { mutableStateOf(30) }
    var samples by remember { mutableStateOf(emptyList<Double>()) }
    var evaluation by remember { mutableStateOf<CableTestEvaluation?>(null) }

    LaunchedEffect(running) {
        if (running) {
            val collected = mutableListOf<Double>()
            val readings = mutableListOf<BatteryReading>()
            samples = emptyList()
            evaluation = null
            secondsLeft = 30
            repeat(30) { second ->
                val sample = readCurrentBattery(context)
                val current = sample?.normalizedCurrentMilliAmps
                if (sample != null && current != null && current > 0.0) {
                    collected.add(current)
                    readings.add(sample)
                    samples = collected.toList()
                }
                delay(1_000)
                secondsLeft = 29 - second
            }
            evaluation = CableTestMath.evaluate(collected, minimumSamples = 10)?.copy(
                averagePowerWatts = readings.mapNotNull { it.powerWatts }.takeIf { it.isNotEmpty() }?.average(),
                batteryPercent = readings.lastOrNull()?.percent,
                temperatureC = readings.lastOrNull()?.temperatureC?.toDouble()
            )
            running = false
        }
    }

    Text("Тест кабеля и зарядного устройства", style = MaterialTheme.typography.titleLarge)
    Text(
        "Измерение длится 30 секунд. Сравнивайте результаты на одном телефоне при одинаковом уровне заряда и температуре.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.secondary
    )
    OutlinedTextField(
        value = testName,
        onValueChange = { testName = it.take(40) },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Название кабеля / адаптера") },
        singleLine = true,
        enabled = !running
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { running = true }, enabled = !running) { Text("Начать 30-секундный тест") }
        if (running) Button(onClick = { running = false }) { Text("Остановить") }
    }
    if (running) Text("Осталось: $secondsLeft с · пригодных замеров: ${samples.size}")
    evaluation?.let { result ->
        InfoCard("Средний ток батареи", String.format(Locale.getDefault(), "%.0f мА", result.averageCurrentMa))
        InfoCard("Стабильность показаний", result.stabilityPercent.toString() + "%")
        result.averagePowerWatts?.let { InfoCard("Средняя мощность АКБ", String.format(Locale.getDefault(), "%.2f Вт", it)) }
        result.batteryPercent?.let { InfoCard("Заряд во время теста", "$it%") }
        result.temperatureC?.let { InfoCard("Температура АКБ", String.format(Locale.getDefault(), "%.1f °C", it)) }
        Text("Оценка описывает стабильность тока батареи, а не качество USB-кабеля и не мощность на USB-входе.")
        Button(
            onClick = {
                val record = CableTestMath.createRecord(
                    name = testName,
                    averageCurrentMa = result.averageCurrentMa,
                    stabilityPercent = result.stabilityPercent,
                    sampleCount = result.sampleCount,
                    recordedAt = System.currentTimeMillis(),
                    averagePowerWatts = result.averagePowerWatts,
                    batteryPercent = result.batteryPercent,
                    temperatureC = result.temperatureC
                )
                if (record != null) {
                    onSave(record)
                    evaluation = null
                    testName = ""
                }
            },
            enabled = true
        ) { Text("Сохранить результат") }
    }
    if (!running && samples.isNotEmpty() && evaluation == null) {
        Text(
            "Недостаточно достоверных замеров для результата. Проверьте, что зарядка подключена, и повторите тест.",
            color = MaterialTheme.colorScheme.secondary,
            style = MaterialTheme.typography.bodySmall
        )
    }
    Spacer(Modifier.height(12.dp))
    TextButton(onClick = { usbFormExpanded = !usbFormExpanded }) {
        Text(if (usbFormExpanded) "Скрыть ручной замер USB-тестером" else "Добавить ручной замер USB-тестером")
    }
    if (usbFormExpanded) {
        Text("Ручной замер USB-тестером", style = MaterialTheme.typography.titleMedium)
        Text(
            "Перенесите показания внешнего USB-тестера. Это данные прибора, не датчики телефона. Для сравнения сохраните один замер на выходе адаптера и второй на конце кабеля при одинаковом режиме зарядки и близкой нагрузке.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.secondary
        )
        OutlinedTextField(
            value = adapterName, onValueChange = { adapterName = it.take(40) },
            modifier = Modifier.fillMaxWidth(), label = { Text("Адаптер (название / модель)") }, singleLine = true
        )
        OutlinedTextField(
            value = usbCableName, onValueChange = { usbCableName = it.take(40) },
            modifier = Modifier.fillMaxWidth(), label = { Text("Кабель (название)") }, singleLine = true
        )
        OutlinedTextField(
            value = usbVoltageText, onValueChange = { usbVoltageText = it.take(12).replace(',', '.') },
            modifier = Modifier.fillMaxWidth(), label = { Text("Напряжение USB, В") }, singleLine = true
        )
        OutlinedTextField(
            value = usbCurrentText, onValueChange = { usbCurrentText = it.take(12).replace(',', '.') },
            modifier = Modifier.fillMaxWidth(), label = { Text("Ток USB, А") }, singleLine = true
        )
        Text("Точка измерения", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { usbMeasurementPoint = UsbMeasurementPoint.ADAPTER_OUTPUT },
                enabled = usbMeasurementPoint != UsbMeasurementPoint.ADAPTER_OUTPUT
            ) { Text("Выход адаптера") }
            Button(
                onClick = { usbMeasurementPoint = UsbMeasurementPoint.CABLE_END },
                enabled = usbMeasurementPoint != UsbMeasurementPoint.CABLE_END
            ) { Text("Конец кабеля") }
        }
        Button(onClick = {
            val voltage = usbVoltageText.toDoubleOrNull()
            val current = usbCurrentText.toDoubleOrNull()
            val record = if (voltage != null && current != null) UsbTesterMeasurement.create(
                adapterName, usbCableName, voltage, current, System.currentTimeMillis(),
                measurementPoint = usbMeasurementPoint
            ) else null
            if (record == null) {
                usbInputError = "Проверьте названия и значения: напряжение 1–50 В, ток больше 0 и не выше 20 А."
            } else {
                onSaveUsbTester(record)
                adapterName = ""
                usbCableName = ""
                usbVoltageText = ""
                usbCurrentText = ""
                usbInputError = null
            }
        }) { Text("Сохранить показания USB") }
        usbInputError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
    if (usbTesterRecords.isNotEmpty()) {
        Text("Измерения USB-тестера", style = MaterialTheme.typography.titleMedium)
        usbTesterRecords.forEach { record ->
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(record.adapterName + " · " + record.cableName, fontWeight = FontWeight.SemiBold)
                    Text(String.format(Locale.getDefault(), "%.2f В × %.3f А = %.2f Вт", record.voltageV, record.currentA, record.powerW))
                    Text(
                        when (record.measurementPoint) {
                            UsbMeasurementPoint.ADAPTER_OUTPUT -> "Точка: выход адаптера"
                            UsbMeasurementPoint.CABLE_END -> "Точка: конец кабеля"
                            UsbMeasurementPoint.UNSPECIFIED -> "Точка измерения не указана (старая запись)"
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(formatTime(record.recordedAt), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { onDeleteUsbTester(record.id) }) { Text("Удалить замер USB") }
                }
            }
        }
        UsbTesterMeasurement.compare(usbTesterRecords)?.let { comparison ->
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Разница напряжения до и после кабеля", fontWeight = FontWeight.SemiBold)
                    Text(String.format(
                        Locale.getDefault(),
                        "%+.3f В (%+.1f%%)",
                        comparison.voltageDropV,
                        comparison.voltageDropPercent
                    ), style = MaterialTheme.typography.titleLarge)
                    Text(String.format(
                        Locale.getDefault(),
                        "Адаптер: %.2f В · конец кабеля: %.2f В · ток: %.2f А",
                        comparison.adapterVoltageV,
                        comparison.cableEndVoltageV,
                        comparison.currentA
                    ))
                    Text(
                        if (comparison.voltageDropV >= 0.0)
                            "Положительное значение означает, что на конце кабеля напряжение ниже."
                        else
                            "Отрицательное значение означает, что на конце кабеля измерено напряжение выше; перепроверьте точки и условия измерения."
                    )
                    comparison.estimatedResistanceMilliOhms?.let { resistance ->
                        Text(String.format(
                            Locale.getDefault(),
                            "Оценка сопротивления кабеля и контактов: %.1f мОм",
                            resistance
                        ))
                    }
                    comparison.estimatedLossWatts?.let { loss ->
                        Text(String.format(
                            Locale.getDefault(),
                            "Расчётные потери мощности: %.2f Вт",
                            loss
                        ))
                    }
                    Text("Сопротивление и потери рассчитаны по разнице напряжения и среднему току; это оценка всего участка вместе с контактами, а не лабораторное измерение кабеля. Пара подобрана для одного адаптера и кабеля, при близком токе (разница не более 5% или 0,05 А) и интервале до 30 минут. Режим USB-PD и нагрузка должны оставаться одинаковыми.")
                }
            }
        }
    }
    if (records.isNotEmpty()) {
        Text("Сравнение сохранённых результатов", style = MaterialTheme.typography.titleMedium)
        records.forEachIndexed { index, record ->
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${index + 1}. ${record.name}", fontWeight = FontWeight.SemiBold)
                    Text("Стабильность: ${record.stabilityPercent}% · средний ток АКБ: ${record.averageCurrentMa.toInt()} мА")
                    Text("Замеров: ${record.sampleCount} · ${formatTime(record.recordedAt)}", style = MaterialTheme.typography.bodySmall)
                    record.averagePowerWatts?.let { Text("Мощность АКБ: ${String.format(Locale.getDefault(), "%.2f", it)} Вт") }
                    record.batteryPercent?.let { Text("Заряд: ${it}%") }
                    record.temperatureC?.let { Text("Температура: ${String.format(Locale.getDefault(), "%.1f", it)} °C") }
                    TextButton(onClick = { onDelete(record.id) }) { Text("Удалить замер") }
                }
            }
        }
    }
}

@Composable
private fun AlertSwitch(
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

@Composable
private fun HistoryScreen(
    sessions: List<ChargeSession>,
    idleSessions: List<IdleDrainSession>,
    cableRecords: List<CableTestRecord>,
    usbTesterRecords: List<UsbTesterRecord>,
    onDeleteCableTest: (String) -> Unit,
    onSaveCableTest: (CableTestRecord) -> Unit,
    onSaveUsbTester: (UsbTesterRecord) -> Unit,
    onDeleteUsbTester: (String) -> Unit
) {
    Text("История зарядок", style = MaterialTheme.typography.headlineSmall)
    InfoCard("Сохранено сессий", sessions.size.toString())
    Text("Разряд в покое", style = MaterialTheme.typography.titleLarge)
    InfoCard("Ночных интервалов", idleSessions.size.toString())
    if (idleSessions.isEmpty()) {
        Text("Для учёта разряда выключите экран и отключите питание. Мониторинг должен оставаться включённым.", color = MaterialTheme.colorScheme.secondary)
    } else {
        idleSessions.takeLast(20).asReversed().forEach { idle ->
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(formatTime(idle.startedAt) + " — " + formatTime(idle.endedAt), style = MaterialTheme.typography.titleSmall)
                    Text("${idle.startPercent}% → ${idle.endPercent}%", style = MaterialTheme.typography.titleLarge)
                    Text("Длительность: ${idle.durationMinutes} мин · замеров: ${idle.sampleCount}")
                    Text("Темп разряда: ${String.format(Locale.getDefault(), "%.2f", idle.percentPerHour)} п.п./ч")
                }
            }
        }
    }
    if (sessions.isEmpty()) {
        ElevatedCard(Modifier.fillMaxWidth()) {
            Text(
                "История начнёт заполняться после включения мониторинга и первой зарядной сессии.",
                modifier = Modifier.padding(16.dp),
                color = MaterialTheme.colorScheme.secondary
            )
        }
    } else {
        sessions.forEach { session ->
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val endTime = session.endedAt?.let { formatTime(it) } ?: "идёт сейчас"
                    Text(formatTime(session.startedAt) + " — " + endTime, style = MaterialTheme.typography.titleSmall)
                    Text(session.startPercent.toString() + "% → " + (session.endPercent?.toString() ?: "…"), style = MaterialTheme.typography.titleLarge)
                    if (session.endedAt != null) {
                        Text("Использовано циклов: " + formatCycles(session.usedCycles))
                        Text("Взвешенный износ: " + formatCycles(session.weightedWear))
                    } else Text("Итог циклов и износа будет рассчитан после отключения питания.")
                    session.maxTemperatureC?.let { Text("Максимальная температура: " + it + " °C") }
                    session.peakPowerMilliWatts?.let { Text("Пиковая мощность батареи: " + it + " мВт") }
                    session.estimatedCapacityMah?.let { Text("Расчётная ёмкость по сессии: " + it.toInt() + " мА·ч") }
                }
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    Text("Тесты кабелей и адаптеров", style = MaterialTheme.typography.titleLarge)
    CableTestPanel(
        records = cableRecords,
        onSave = onSaveCableTest,
        onDelete = onDeleteCableTest,
        usbTesterRecords = usbTesterRecords,
        onSaveUsbTester = onSaveUsbTester,
        onDeleteUsbTester = onDeleteUsbTester
    )
}

@Composable
private fun InfoCard(title: String, value: String) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.secondary
            )
            Text(value, style = MaterialTheme.typography.titleMedium)
        }
    }
}

private fun readCurrentBattery(context: Context): BatteryReading? {
    val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
    val manager = context.getSystemService(BatteryManager::class.java) ?: return null
    val settings = BatteryAlertSettings.load(context)
    return BatteryTelemetryReader.read(
        manager, intent,
        currentUnit = settings.currentUnit,
        invertCurrentSign = settings.invertCurrentSign
    )
}

private fun formatCycles(value: Double): String = String.format(Locale.US, "%.2f", value)

private fun formatDuration(minutes: Long): String {
    val hours = minutes / 60
    val remainder = minutes % 60
    return if (hours > 0) "$hours ч $remainder мин" else "$remainder мин"
}

private fun formatTime(timestamp: Long): String =
    SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(timestamp))


@Composable
private fun NightClockScreen(reading: BatteryReading?, onExit: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var clockText by remember { mutableStateOf(SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())) }
    var shiftStep by remember { mutableStateOf(0) }
    BackHandler(onBack = onExit)
    DisposableEffect(context) {
        val activity = context as? Activity
        val window = activity?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val controller = window?.let { androidx.core.view.WindowInsetsControllerCompat(it, it.decorView) }
        controller?.systemBarsBehavior =
            androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    LaunchedEffect(Unit) {
        var seconds = 0
        while (true) {
            clockText = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            delay(1_000)
            seconds += 1
            if (seconds % 60 == 0) shiftStep += 1
        }
    }
    val shift = NightClockPosition.offsetForStep(shiftStep)
    Box(modifier.fillMaxSize().background(Color.Black).clickable(onClick = onExit), contentAlignment = Alignment.Center) {
        Column(Modifier.offset(x = shift.first.dp, y = shift.second.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(clockText, color = Color(0xFF477A58), fontSize = 76.sp, fontWeight = FontWeight.Light, textAlign = TextAlign.Center)
            Text("АКБ " + (reading?.percent?.let { "$it%" } ?: "—"), color = Color(0xFF355C43), style = MaterialTheme.typography.titleLarge)
            Text(reading?.temperatureC?.let { String.format(Locale.getDefault(), "%.1f °C", it) } ?: "— °C", color = Color(0xFF355C43), style = MaterialTheme.typography.bodyLarge)
            val status = when {
                reading == null -> "Нет данных о зарядке"
                reading.status == BatteryManager.BATTERY_STATUS_FULL -> "Заряжен"
                reading.charging -> "Заряжается"
                reading.plugged -> "Питание подключено"
                else -> "Разряд"
            }
            Text(status, color = Color(0xFF355C43), style = MaterialTheme.typography.bodyMedium)
            Text(
                reading?.powerWatts?.let { String.format(Locale.getDefault(), "%+.2f Вт", if (reading.charging) it else -it) }
                    ?: reading?.normalizedCurrentMilliAmps?.let { String.format(Locale.getDefault(), "%+.0f мА", it) }
                    ?: "Мощность / ток: нет данных",
                color = Color(0xFF355C43), style = MaterialTheme.typography.bodyLarge
            )
            Text("Коснитесь экрана, чтобы выйти", color = Color(0xFF294633), style = MaterialTheme.typography.bodySmall)
        }
    }
}
