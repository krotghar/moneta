package app.moneta.feature.analytics.ui.wide

import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.recurring.RecurringPatternKey
import app.moneta.feature.analytics.state.AnalyticsSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The edits made from the reports, each with «Вернуть». [scope] runs on the main thread, as [undo] wants. */
internal class WideEdits(private val session: AnalyticsSession, private val undo: UndoHistory?, private val scope: CoroutineScope) {
    fun setHidden(key: RecurringPatternKey, name: String, hidden: Boolean) =
        edit(if (hidden) "Скрыто: $name" else "Снова в списке: $name", { session.writeHidden(key, hidden) }, { session.writeHidden(key, !hidden) })

    fun setCountInSavings(id: AccountId, name: String, value: Boolean) = edit(
        if (value) "В запасе учитываем: $name" else "В запасе не учитываем: $name",
        { session.writeCountInSavings(id, value) },
        { session.writeCountInSavings(id, !value) },
    )

    private fun edit(text: String, write: suspend () -> Unit, takeBack: suspend () -> Unit) {
        // Leaving the section right after the click must not cancel the write.
        scope.launch {
            withContext(NonCancellable) {
                write()
                undo?.record(text, undo = takeBack)
            }
        }
    }
}
