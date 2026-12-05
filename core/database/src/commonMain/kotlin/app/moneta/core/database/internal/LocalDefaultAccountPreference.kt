package app.moneta.core.database.internal

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToOneOrNull
import app.moneta.core.database.LocalStateKeys
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.common.DefaultAccountPreference
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlin.uuid.Uuid

/** In `local_state`: each device (each family member) has its own default account. */
internal class LocalDefaultAccountPreference(
    private val database: MonetaDatabase,
    private val dispatcher: CoroutineDispatcher,
) : DefaultAccountPreference {
    private val queries get() = database.settingQueries

    override fun observe(): Flow<AccountId?> =
        queries.selectLocal(LocalStateKeys.DEFAULT_ACCOUNT).asFlow().mapToOneOrNull(dispatcher).map { value ->
            value?.let { Uuid.parseOrNull(it) }?.let(::AccountId)
        }

    override suspend fun set(id: AccountId) {
        withContext(dispatcher) { queries.upsertLocal(LocalStateKeys.DEFAULT_ACCOUNT, id.value.toString()) }
    }
}
