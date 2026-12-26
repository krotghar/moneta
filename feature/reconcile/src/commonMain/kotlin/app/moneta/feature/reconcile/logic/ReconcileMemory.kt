package app.moneta.feature.reconcile.logic

import app.moneta.core.model.account.AccountId
import kotlinx.coroutines.flow.MutableStateFlow

/** Where the table of a wide screen stood; [of] names the rows the place is good for. */
internal data class ScrollSpot(val index: Int = 0, val offset: Int = 0, val of: Any? = null)

/** What one reconciliation remembers: the file, the decisions over it and the place in the table. */
internal class KeptSession(val accountId: AccountId?) {
    val state = MutableStateFlow(ReconcileSession(accountId))
    var scroll = ScrollSpot()

    fun reset() {
        state.value = ReconcileSession(accountId)
        scroll = ScrollSpot()
    }
}

/**
 * The reconciliations of the wide screen, one per account of the route: they outlive the screen, in memory only. Call
 * from the main thread.
 */
class ReconcileMemory {
    private val sessions = mutableMapOf<AccountId?, KeptSession>()

    /**
     * A narrow screen always starts anew, and so does a route whose reconciliation was switched to another account:
     * «Сверить» of an account does not open the one of another.
     */
    internal fun sessionOf(accountId: AccountId?, wide: Boolean): KeptSession =
        sessions[accountId]?.takeIf { wide && (accountId == null || it.state.value.accountId == accountId) }
            ?: KeptSession(accountId)

    /** A session without a statement does not take the place of one that has it. */
    internal fun keep(session: KeptSession) {
        val old = sessions[session.accountId]
        if (old == null || session.loaded() || !old.loaded()) sessions[session.accountId] = session
    }

    private fun KeptSession.loaded() = state.value.file is FileState.Loaded

    /** Forgets everything; a screen still shown goes back to its start. */
    fun clear() = sessions.values.forEach { it.reset() }
}
