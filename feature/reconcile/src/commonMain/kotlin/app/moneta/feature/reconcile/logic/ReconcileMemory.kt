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
 * The reconciliations of the wide screen: they outlive the screen, in memory only. One with a statement is found by the
 * account it is about, whichever card it was started from. Call from the main thread.
 */
class ReconcileMemory {
    private val sessions = mutableListOf<KeptSession>()

    /** A narrow screen always starts anew. A route without an account takes what was started without one. */
    internal fun sessionOf(accountId: AccountId?, wide: Boolean): KeptSession {
        val found = when {
            !wide -> null
            accountId == null -> sessions.lastOrNull { it.accountId == null && it.loaded() }
                ?: sessions.lastOrNull { it.accountId == null }
            else -> sessions.lastOrNull { it.loaded() && it.state.value.accountId == accountId }
        }
        return found ?: KeptSession(accountId)
    }

    /**
     * A statement replaces the earlier one of its account. Of the sessions without one only the last is held, for
     * [clear] to reach the screen it is on.
     */
    internal fun keep(session: KeptSession) {
        sessions.removeAll {
            it !== session && (!it.loaded() || (session.loaded() && it.state.value.accountId == session.state.value.accountId))
        }
        if (sessions.none { it === session }) sessions.add(session)
    }

    private fun KeptSession.loaded() = state.value.file is FileState.Loaded

    /**
     * Forgets everything; a screen still shown goes back to its start. The emptied sessions stay until the next [keep]:
     * one of them may be on the screen, and forgetting can happen again.
     */
    fun clear() = sessions.forEach { it.reset() }
}
