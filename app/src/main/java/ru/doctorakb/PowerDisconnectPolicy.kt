package ru.doctorakb

/** Only sessions started by the charging automation are stopped after unplugging. */
internal object PowerDisconnectPolicy {
    fun shouldStopAfterDisconnect(
        autoStartEnabled: Boolean,
        startedAutomatically: Boolean
    ): Boolean = autoStartEnabled && startedAutomatically
}

/** Existing services can handle a reset in place; recreated services must run full startup. */
internal object MonitoringCommandPolicy {
    fun shouldReturnAfterReset(hasEnteredForeground: Boolean): Boolean = hasEnteredForeground
}
