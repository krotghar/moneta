package app.moneytracker.feature.backup.settings

import kotlin.time.Instant

sealed interface LastExport {
    /** Not read yet: the card shows no title. */
    data object Loading : LastExport

    /** Nothing was exported yet. */
    data object Never : LastExport

    data class At(val time: Instant) : LastExport
}
