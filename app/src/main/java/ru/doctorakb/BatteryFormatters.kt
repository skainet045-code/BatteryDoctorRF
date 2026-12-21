package ru.doctorakb

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/** Единый формат чисел интерфейса: русская локаль и десятичная запятая. */
object BatteryFormatters {
    private val symbols: DecimalFormatSymbols
        get() = DecimalFormatSymbols(Locale("ru", "RU")).apply {
            decimalSeparator = ','
            groupingSeparator = '\u00A0'
        }

    fun number(value: Double?, decimals: Int = 1, signed: Boolean = false): String {
        if (value == null || !value.isFinite()) return "—"
        val precision = decimals.coerceIn(0, 6)
        val pattern = buildString {
            append('0')
            if (precision > 0) {
                append('.')
                repeat(precision) { append('0') }
            }
        }
        val formatter = DecimalFormat(pattern, symbols)
        if (signed) formatter.positivePrefix = "+"
        return formatter.format(value)
    }

    fun temperature(value: Double?): String = number(value, 1) + if (value == null) "" else " °C"
    fun voltage(millivolts: Int?): String {
        if (millivolts == null || millivolts <= 0) return "—"
        return "${number(millivolts / 1000.0, 2)} В (${millivolts} мВ)"
    }
    fun voltageVolts(millivolts: Int?): String =
        if (millivolts == null || millivolts <= 0) "—" else "${number(millivolts / 1000.0, 2)} В"
    fun current(milliamps: Double?, signed: Boolean = false): String =
        if (milliamps == null || !milliamps.isFinite()) "—" else "${number(milliamps, 0, signed)} мА"
    fun power(watts: Double?, signed: Boolean = false): String =
        if (watts == null || !watts.isFinite()) "—" else "${number(watts, 2, signed)} Вт"
    fun powerMilliwatts(milliwatts: Long?): String =
        if (milliwatts == null) "—" else power(milliwatts / 1000.0)
}
