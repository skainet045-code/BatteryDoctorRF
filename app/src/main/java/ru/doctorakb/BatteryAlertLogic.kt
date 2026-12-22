package ru.doctorakb

data class BatteryAlertTransition(
    val shouldNotify: Boolean,
    val nextActive: Boolean
)

/**
 * Edge-triggering with caller-supplied hysteresis. This prevents a notification
 * from repeating on every sample while a threshold remains exceeded.
 */
object BatteryAlertLogic {
    fun transition(
        isTriggered: Boolean,
        shouldReset: Boolean,
        wasActive: Boolean
    ): BatteryAlertTransition {
        if (shouldReset) return BatteryAlertTransition(shouldNotify = false, nextActive = false)
        if (isTriggered && !wasActive) {
            return BatteryAlertTransition(shouldNotify = true, nextActive = true)
        }
        return BatteryAlertTransition(shouldNotify = false, nextActive = wasActive)
    }

    fun lowBatterySpokenMessage(percent: Int?): String? =
        percent?.let { "Низкий заряд аккумулятора: осталось $it процентов." }

    fun highChargeSpokenMessage(percent: Int): String =
        "Достигнут установленный предел зарядки: $percent процентов."

    fun highTemperatureSpokenMessage(temperatureC: Int): String =
        "Внимание. Высокая температура аккумулятора: $temperatureC градусов."

    fun fullChargeSpokenMessage(): String =
        "Аккумулятор полностью заряжен."
}
