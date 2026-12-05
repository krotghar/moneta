package app.moneta.core.model.common

import app.moneta.core.model.account.AccountId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** The account a new operation starts from (6.10); kept on this device only, not synced. */
interface DefaultAccountPreference {
    /** The chosen account; `null` — not chosen yet. */
    fun observe(): Flow<AccountId?>

    suspend fun set(id: AccountId)

    object None : DefaultAccountPreference {
        override fun observe(): Flow<AccountId?> = flowOf(null)

        override suspend fun set(id: AccountId) = Unit
    }
}
