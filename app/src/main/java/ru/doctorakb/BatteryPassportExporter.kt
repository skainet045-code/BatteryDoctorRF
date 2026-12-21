package ru.doctorakb

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class BatteryPassportData(
    val deviceModel: String,
    val checkedAtMillis: Long,
    val designCapacityMah: Int?,
    val estimatedCapacityMah: Double?,
    val healthPercent: Int?,
    val recordedCycles: Double?,
    val peakTemperatureC: Double?
)

/** Generates and shares a local PNG. No network or third-party image library is used. */
object BatteryPassportExporter {
    fun share(context: Context, data: BatteryPassportData) {
        val bitmap = render(data)
        val directory = File(context.cacheDir, "shared").apply { mkdirs() }
        val file = File(directory, "battery-passport-${data.checkedAtMillis}.png")
        FileOutputStream(file).use { output ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                "Не удалось создать изображение паспорта АКБ."
            }
        }
        bitmap.recycle()

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(context.contentResolver, "Паспорт АКБ", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(sendIntent, context.getString(R.string.battery_passport_share_title))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    internal fun render(data: BatteryPassportData): Bitmap {
        val width = 1_200
        val height = 1_500
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(12, 19, 32))

        val panelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(25, 38, 58)
        }
        canvas.drawRoundRect(RectF(48f, 48f, 1_152f, 1_452f), 44f, 44f, panelPaint)

        fun drawText(
            value: String,
            x: Float,
            y: Float,
            size: Float,
            color: Int,
            bold: Boolean = false
        ) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                textSize = size
                typeface = Typeface.create(
                    if (bold) "sans-serif-medium" else "sans-serif",
                    Typeface.NORMAL
                )
            }
            canvas.drawText(value, x, y, paint)
        }

        val white = Color.rgb(245, 248, 252)
        val muted = Color.rgb(174, 188, 207)
        val accent = Color.rgb(89, 205, 151)
        drawText("ДОКТОР АКБ И ЗАРЯДКИ", 96f, 142f, 30f, accent, true)
        drawText("ПАСПОРТ АККУМУЛЯТОРА", 96f, 226f, 48f, white, true)
        drawText(data.deviceModel.take(48), 96f, 286f, 32f, muted)
        val date = SimpleDateFormat("dd MMMM yyyy, HH:mm", Locale("ru", "RU"))
            .format(Date(data.checkedAtMillis))
        drawText("Проверено: $date", 96f, 342f, 25f, muted)

        val separator = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(61, 79, 104)
            strokeWidth = 2f
        }
        val rowTop = 420f
        val rowGap = 145f
        val labels = listOf(
            "Проектная ёмкость" to (data.designCapacityMah?.let { "$it мА·ч" } ?: "—"),
            "Оценочная ёмкость" to (data.estimatedCapacityMah
                ?.takeIf { it.isFinite() && it > 0.0 }
                ?.let { "${BatteryFormatters.number(it, 0)} мА·ч" } ?: "—"),
            "Оценка ресурса" to (data.healthPercent?.let { "$it%" } ?: "—"),
            "Зафиксированные циклы" to (data.recordedCycles
                ?.takeIf { it.isFinite() && it >= 0.0 }
                ?.let { BatteryFormatters.number(it, 2) } ?: "—")
        )
        labels.forEachIndexed { index, (label, value) ->
            val y = rowTop + index * rowGap
            drawText(label, 96f, y, 27f, muted)
            drawText(value, 96f, y + 55f, 39f, white, true)
            canvas.drawLine(96f, y + 82f, 1_104f, y + 82f, separator)
        }

        val temperature = data.peakTemperatureC?.takeIf { it.isFinite() && it in -30.0..100.0 }
        val temperatureText = when {
            temperature == null -> "Нет достоверных данных"
            temperature > 40.0 -> "Повышенная: ${BatteryFormatters.number(temperature, 1)} °C"
            temperature < 0.0 -> "Низкая: ${BatteryFormatters.number(temperature, 1)} °C"
            else -> "В пределах нормы: ${BatteryFormatters.number(temperature, 1)} °C"
        }
        drawText("Температурный режим", 96f, 1_040f, 27f, muted)
        drawText(temperatureText, 96f, 1_096f, 32f, if (temperature != null && temperature > 40.0) Color.rgb(255, 177, 110) else white, true)

        drawText("Локальная расчётная оценка по данным устройства.", 96f, 1_300f, 23f, muted)
        drawText("Не является заводской диагностикой или гарантией ресурса.", 96f, 1_344f, 21f, muted)
        drawText("Создано на устройстве · данные не отправляются автоматически", 96f, 1_408f, 18f, accent)
        return bitmap
    }
}
