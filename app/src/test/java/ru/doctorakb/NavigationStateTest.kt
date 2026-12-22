package ru.doctorakb

import org.junit.Assert.assertEquals
import org.junit.Test

class NavigationStateTest {
    @Test
    fun startsOnHome() {
        assertEquals(MainDestination.HOME, NavigationState().destination)
    }

    @Test
    fun selectingStatisticsPreservesSelectedStatisticsSection() {
        val state = NavigationState()
            .selectStatisticsSection(StatisticsSection.HISTORY)
            .selectDestination(MainDestination.STATISTICS)

        assertEquals(MainDestination.STATISTICS, state.destination)
        assertEquals(StatisticsSection.HISTORY, state.statisticsSection)
    }

    @Test
    fun backFromStatisticsReturnsToHome() {
        val state = NavigationState(destination = MainDestination.STATISTICS)
        assertEquals(MainDestination.HOME, state.back()?.destination)
    }

    @Test
    fun backFromHomeDoesNothing() {
        assertEquals(null, NavigationState().back())
    }
}
