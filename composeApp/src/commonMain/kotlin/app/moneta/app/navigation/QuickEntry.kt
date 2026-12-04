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

/** The app shortcut («Расход», «Доход», «Перевод») the app was opened with, waiting for the shell to open the entry. */
class QuickEntryInbox {
    private val mutablePending = MutableStateFlow<QuickEntryKind?>(null)
    val pending: StateFlow<QuickEntryKind?> = mutablePending.asStateFlow()

    fun offer(kind: QuickEntryKind) {
        mutablePending.value = kind
    }

    fun consume() {
        mutablePending.value = null
    }
}
