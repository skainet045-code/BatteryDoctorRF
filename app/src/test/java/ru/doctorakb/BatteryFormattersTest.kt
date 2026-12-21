package ru.doctorakb

import org.junit.Assert.assertEquals
import org.junit.Test

class BatteryFormattersTest {
    @Test fun decimalSeparatorIsAlwaysRussian() {
        assertEquals("33,7", BatteryFormatters.number(33.7, 1))
    }
    @Test fun signedCurrentUsesPlusForCharging() {
        assertEquals("+1387 мА", BatteryFormatters.current(1387.0, signed = true))
    }
    @Test fun voltageShowsVoltsAndMillivolts() {
        assertEquals("4,28 В (4279 мВ)", BatteryFormatters.voltage(4279))
    }
    @Test fun powerUsesWattsWithTwoDecimals() {
        assertEquals("10,54 Вт", BatteryFormatters.powerMilliwatts(10539))
    }
}
