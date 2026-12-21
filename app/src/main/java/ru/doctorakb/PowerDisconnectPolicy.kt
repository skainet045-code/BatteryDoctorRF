package ru.doctorakb

/** Only sessions started by the charging automation are stopped after unplugging. */
internal object PowerDisconnectPolicy {
    fun shouldStopAfterDisconnect(
        autoStartEnabled: Boolean,
        startedAutomatically: Boolean
    ): Boolean = autoStartEnabled && startedAutomatically
}
