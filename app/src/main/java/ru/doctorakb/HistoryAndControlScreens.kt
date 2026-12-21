package ru.doctorakb

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ManufacturerProfileSelector(
    selectedProfile: BatteryManufacturerProfile,
    onProfileSelected: (BatteryManufacturerProfile) -> Unit
) {
    var sheetVisible by remember { mutableStateOf(false) }
    val description = when (selectedProfile) {
        BatteryManufacturerProfile.AUTO_DETECT -> "Профиль будет определён по модели устройства"
        BatteryManufacturerProfile.SAMSUNG_ONE_UI -> "Правила телеметрии для Samsung One UI"
        BatteryManufacturerProfile.XIAOMI_POCO -> "Профиль Xiaomi, Redmi и POCO"
        BatteryManufacturerProfile.REALME_OPPO_ONEPLUS -> "Профиль Realme, OPPO и OnePlus"
        BatteryManufacturerProfile.GOOGLE_PIXEL -> "Профиль Google Pixel"
        BatteryManufacturerProfile.HUAWEI_HONOR -> "Профиль Huawei и Honor"
    }
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Профиль производителя", style = MaterialTheme.typography.titleMedium)
            Text(selectedProfile.title, fontWeight = FontWeight.SemiBold)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
            Button(onClick = { sheetVisible = true }) { Text("Выбрать профиль") }
        }
    }
    if (sheetVisible) {
        ModalBottomSheet(onDismissRequest = { sheetVisible = false }) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text("Профиль производителя", style = MaterialTheme.typography.titleLarge)
                BatteryManufacturerProfile.entries.forEach { profile ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                            Text(profile.title, fontWeight = FontWeight.Medium)
                        }
                        RadioButton(
                            selected = selectedProfile == profile,
                            onClick = {
                                onProfileSelected(profile)
                                sheetVisible = false
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun BatteryOptimizationCard(
    ignoringOptimizations: Boolean,
    onOpenSettings: () -> Unit
) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Стабильность работы в фоне", style = MaterialTheme.typography.titleMedium)
            Text(
                if (ignoringOptimizations) "Ограничения оптимизации батареи для приложения отключены."
                else "Система может ограничивать фоновые задачи. Для более надёжной записи сессий и автостарта при подключении зарядки рекомендуется разрешить работу без оптимизации батареи.",
                color = MaterialTheme.colorScheme.secondary,
                style = MaterialTheme.typography.bodySmall
            )
            if (!ignoringOptimizations) {
                Button(onClick = onOpenSettings) { Text("Отключить ограничение батареи") }
            }
            Text(
                "Samsung One UI: добавьте приложение в список никогда не переводимых в сон. Xiaomi / MIUI: разрешите автозапуск и выберите «Нет ограничений» для фоновой работы. Названия пунктов могут отличаться в зависимости от версии прошивки.",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
