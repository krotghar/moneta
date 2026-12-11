package app.moneta.core.model.account.goal

import app.moneta.core.model.common.DomainException
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Keeps the old single goal of an account (3.6) out of the data: each one becomes a goal envelope (8.7). Catches the
 * goals made before 8.7, restored from a backup or synced from an older app of the family.
 */
class AccountGoalAdopter(
    private val accounts: AccountRepository,
    private val goals: SavingsGoalRepository,
) {
    /** Adopts until cancelled: on start and whenever the accounts change. */
    suspend fun run() {
        accounts.observeAccounts(includeArchived = true)
            .map { list -> list.filter { it.goal != null }.map { it.id } }
            .distinctUntilChanged()
            .conflate()
            .collect { found ->
                found.forEach {
                    try {
                        goals.adoptAccountGoal(it)
                    } catch (_: DomainException) {
                        // Deleted meanwhile: nothing to adopt.
                    }
                }
            }
    }
}
