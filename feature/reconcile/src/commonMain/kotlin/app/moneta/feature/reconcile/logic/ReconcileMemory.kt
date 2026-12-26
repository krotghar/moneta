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

    /** A narrow screen always starts anew. */
    internal fun sessionOf(accountId: AccountId?, wide: Boolean): KeptSession =
        sessions[accountId]?.takeIf { wide } ?: KeptSession(accountId)

    internal fun keep(session: KeptSession) {
        sessions[session.accountId] = session
    }

    /** Forgets everything; a screen still shown goes back to its start. */
    fun clear() = sessions.values.forEach { it.reset() }
}
