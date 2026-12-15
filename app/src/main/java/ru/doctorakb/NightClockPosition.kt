package ru.doctorakb

/** Small deterministic offsets used to move OLED clock pixels periodically. */
object NightClockPosition {
    private val positions = listOf(0 to 0, 3 to 0, 3 to 3, 0 to 3, -3 to 3, -3 to 0, -3 to -3, 0 to -3)
    fun offsetForStep(step: Int): Pair<Int, Int> = positions[Math.floorMod(step, positions.size)]
}
