package app.moneta.app.navigation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The kind of a new operation opened from an app shortcut; [name] is the `prefillKind` of the editor route. */
enum class QuickEntryKind {
    EXPENSE,
    INCOME,
    TRANSFER,
    ;

    companion object {
        fun of(value: String?): QuickEntryKind? = entries.firstOrNull { it.name == value }
    }
}

/** An entry from outside the app (shortcut, widget) waiting for the shell to open it. */
class LaunchInbox<T : Any> {
    private val mutablePending = MutableStateFlow<T?>(null)
    val pending: StateFlow<T?> = mutablePending.asStateFlow()

    fun offer(entry: T) {
        mutablePending.value = entry
    }

    fun consume() {
        mutablePending.value = null
    }
}

/** The app shortcut («Расход», «Доход», «Перевод») the app was opened with, waiting for the shell to open the entry. */
typealias QuickEntryInbox = LaunchInbox<QuickEntryKind>

/** A screen a home-screen widget opens. */
enum class ScreenEntry {
    PACE,
    BUDGET,
    ;

    companion object {
        fun of(value: String?): ScreenEntry? = entries.firstOrNull { it.name == value }
    }
}

typealias ScreenEntryInbox = LaunchInbox<ScreenEntry>
