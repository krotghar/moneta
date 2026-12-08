package app.moneta.core.database.internal

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToOneOrNull
import app.moneta.core.database.LocalStateKeys
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.model.common.ReminderStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** In `local_state`: the reminder is a matter of this device. */
internal class LocalReminderStore(
    private val database: MonetaDatabase,
    private val dispatcher: CoroutineDispatcher,
) : ReminderStore {
    private val queries get() = database.settingQueries

    override fun observeEnabled(): Flow<Boolean> =
        queries.selectLocal(LocalStateKeys.REMINDER_ENABLED).asFlow().mapToOneOrNull(dispatcher).map { it != OFF }

    override suspend fun setEnabled(enabled: Boolean) = put(LocalStateKeys.REMINDER_ENABLED, if (enabled) ON else OFF)

    override suspend fun permissionAsked(): Boolean = get(LocalStateKeys.REMINDER_PERMISSION_ASKED) == ON

    override suspend fun markPermissionAsked() = put(LocalStateKeys.REMINDER_PERMISSION_ASKED, ON)

    override suspend fun lastShown(): String? = get(LocalStateKeys.REMINDER_LAST_SHOWN)

    override suspend fun setLastShown(stamp: String) = put(LocalStateKeys.REMINDER_LAST_SHOWN, stamp)

    private suspend fun get(key: String): String? = withContext(dispatcher) { queries.selectLocal(key).executeAsOneOrNull() }

    private suspend fun put(key: String, value: String) {
        withContext(dispatcher) { queries.upsertLocal(key, value) }
    }

    private companion object {
        const val ON = "1"
        const val OFF = "0"
    }
}
