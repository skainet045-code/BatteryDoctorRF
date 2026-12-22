package ru.doctorakb

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerDisconnectPolicyTest {
    @Test
    fun manualMonitoringIsNotStoppedAfterUnplugging() {
        assertFalse(
            PowerDisconnectPolicy.shouldStopAfterDisconnect(
                autoStartEnabled = true,
                startedAutomatically = false
            )
        )
    }

    @Test
    fun automaticallyStartedMonitoringStopsAfterUnpluggingWhenEnabled() {
        assertTrue(
            PowerDisconnectPolicy.shouldStopAfterDisconnect(
                autoStartEnabled = true,
                startedAutomatically = true
            )
        )
    }

    @Test
    fun disablingAutoStartDisablesAutomaticStop() {
        assertFalse(
            PowerDisconnectPolicy.shouldStopAfterDisconnect(
                autoStartEnabled = false,
                startedAutomatically = true
            )
        )
    }
    @Test
    fun resetActionReturnsOnlyWhenServiceIsAlreadyForeground() {
        assertTrue(MonitoringCommandPolicy.shouldReturnAfterReset(hasEnteredForeground = true))
        assertFalse(MonitoringCommandPolicy.shouldReturnAfterReset(hasEnteredForeground = false))
    }

}
