package app.moneta.feature.backup.settings

import app.moneta.core.model.common.ProblemReports
import app.moneta.feature.backup.di.takeFormTab
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Where the form opens. A browser lets a page open a tab only at a click, and the address comes later, from the server. */
internal sealed interface FormTab {
    /** The platform opens an address at any time. */
    data object NotNeeded : FormTab

    /** The browser refused the tab. */
    data object Blocked : FormTab

    /** An empty tab that waits for the address. */
    interface Taken : FormTab {
        fun show(url: String)

        fun close()
    }
}

/** «Сообщить о проблеме», from the settings and from the quick jump: one form at a time. */
class ReportForm internal constructor(private val reports: ProblemReports, private val takeTab: () -> FormTab) {
    constructor(reports: ProblemReports) : this(reports, ::takeFormTab)

    private val _busy = MutableStateFlow(false)

    /** The form address is being prepared. */
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    suspend fun isAvailable(): Boolean = reports.isAvailable()

    /** Call right from the click. [onAddress] — open the address, where no tab was taken for it. */
    fun open(scope: CoroutineScope, onAddress: suspend (String) -> Unit, onBlocked: suspend () -> Unit) {
        if (_busy.value) return
        val tab = takeTab()
        if (tab == FormTab.Blocked) {
            scope.launch { onBlocked() }
            return
        }
        _busy.value = true
        // Undispatched: the tab is closed and the form is free again even if the scope is already cancelled.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var waiting = tab as? FormTab.Taken
            try {
                val url = reports.formUrl() ?: return@launch
                val taken = waiting
                if (taken == null) {
                    onAddress(url)
                } else {
                    taken.show(url)
                    waiting = null
                }
            } finally {
                waiting?.close()
                _busy.value = false
            }
        }
    }

    companion object {
        const val NO_BROWSER = "Не нашлось браузера, чтобы открыть форму"
        const val BLOCKED = "Браузер не открыл форму. Разрешите этому сайту всплывающие окна"
    }
}
