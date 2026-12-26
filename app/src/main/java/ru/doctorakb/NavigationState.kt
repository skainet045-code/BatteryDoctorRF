package ru.doctorakb

internal enum class MainDestination {
    HOME,
    STATISTICS,
    SETTINGS
}

internal enum class StatisticsSection {
    HEALTH,
    HISTORY
}

internal data class NavigationState(
    val destination: MainDestination = MainDestination.HOME,
    val statisticsSection: StatisticsSection = StatisticsSection.HEALTH
) {
    fun selectDestination(next: MainDestination): NavigationState =
        copy(destination = next)

    fun selectStatisticsSection(next: StatisticsSection): NavigationState =
        copy(destination = MainDestination.STATISTICS, statisticsSection = next)

    fun back(): NavigationState? = when (destination) {
        MainDestination.HOME -> null
        MainDestination.STATISTICS, MainDestination.SETTINGS ->
            copy(destination = MainDestination.HOME)
    }
}
