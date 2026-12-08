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

/** A new operation from outside the app: the shortcut kind and, from the «Счёт» widget, its account (UUID string). */
data class QuickEntry(val kind: QuickEntryKind, val accountId: String? = null)

/** The extras of a shortcut or a widget «+»; null when the kind is unknown. */
fun quickEntryOf(kind: String?, accountId: String?): QuickEntry? =
    QuickEntryKind.of(kind)?.let { QuickEntry(it, accountId) }

/**
 * The app shortcut («Расход», «Доход», «Перевод») or the widget «+» the app was opened with, waiting for the shell to
 * open the entry.
 */
typealias QuickEntryInbox = LaunchInbox<QuickEntry>

/** A screen a home-screen widget or the reminder notification (`FEED`, the feed at «Сегодня») opens. */
enum class ScreenEntry {
    PACE,
    BUDGET,
    FEED,
    ;

    companion object {
        fun of(value: String?): ScreenEntry? = entries.firstOrNull { it.name == value }
    }
}

typealias ScreenEntryInbox = LaunchInbox<ScreenEntry>
