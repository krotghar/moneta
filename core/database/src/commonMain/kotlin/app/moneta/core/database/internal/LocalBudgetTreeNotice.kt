package app.moneta.core.database.internal

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToOneOrNull
import app.moneta.core.database.LocalStateKeys
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.model.common.BudgetTreeNotice
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** In `local_state`: each device shows the notice once. */
internal class LocalBudgetTreeNotice(
    private val database: MonetaDatabase,
    private val dispatcher: CoroutineDispatcher,
) : BudgetTreeNotice {
    private val queries get() = database.settingQueries

    override fun observeSeen(): Flow<Boolean> =
        queries.selectLocal(LocalStateKeys.BUDGET_TREE_NOTICE_SEEN).asFlow().mapToOneOrNull(dispatcher).map { it != null }

    override suspend fun markSeen() {
        withContext(dispatcher) { queries.upsertLocal(LocalStateKeys.BUDGET_TREE_NOTICE_SEEN, "1") }
    }
}
