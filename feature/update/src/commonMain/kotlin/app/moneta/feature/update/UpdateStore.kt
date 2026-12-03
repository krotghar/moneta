package app.moneta.feature.update

import app.moneta.core.database.LocalStateKeys
import app.moneta.core.database.SettingQueries
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** When the reminder for [versionCode] was last shown or postponed. */
data class UpdateNudge(val versionCode: Int, val at: Long)

/** Device-local update bookkeeping; `local_state` is not synced and not part of a backup. */
interface UpdateStore {
    suspend fun lastCheckAt(): Long?

    suspend fun setLastCheckAt(epochMillis: Long)

    /** The newest version found by the last answered check, kept between launches until it is installed. */
    suspend fun available(): UpdateInfo?

    suspend fun setAvailable(info: UpdateInfo?)

    suspend fun nudge(): UpdateNudge?

    suspend fun setNudge(nudge: UpdateNudge)

    /** versionCode whose downloaded file waits for the install permission (the process may die meanwhile). */
    suspend fun awaitingPermission(): Int?

    suspend fun setAwaitingPermission(versionCode: Int?)
}

internal class SqlUpdateStore(
    private val queries: SettingQueries,
    private val dispatcher: CoroutineDispatcher,
) : UpdateStore {
    private val json = Json { ignoreUnknownKeys = true }

    private suspend fun read(key: String): String? = withContext(dispatcher) {
        queries.selectLocal(key).executeAsOneOrNull()?.takeIf { it.isNotEmpty() }
    }

    // There is no delete query for `local_state` in this module: an empty value stands for "absent".
    private suspend fun write(key: String, value: String?) = withContext(dispatcher) {
        queries.upsertLocal(key, value.orEmpty())
        Unit
    }

    override suspend fun lastCheckAt(): Long? = read(LocalStateKeys.UPDATE_LAST_CHECK_AT)?.toLongOrNull()

    override suspend fun setLastCheckAt(epochMillis: Long) = write(LocalStateKeys.UPDATE_LAST_CHECK_AT, epochMillis.toString())

    override suspend fun available(): UpdateInfo? =
        read(LocalStateKeys.UPDATE_AVAILABLE)?.let { runCatching { json.decodeFromString<UpdateInfo>(it) }.getOrNull() }

    override suspend fun setAvailable(info: UpdateInfo?) =
        write(LocalStateKeys.UPDATE_AVAILABLE, info?.let { json.encodeToString(UpdateInfo.serializer(), it) })

    override suspend fun nudge(): UpdateNudge? {
        val parts = read(LocalStateKeys.UPDATE_NUDGE)?.split(':') ?: return null
        val versionCode = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val at = parts.getOrNull(1)?.toLongOrNull() ?: return null
        return UpdateNudge(versionCode, at)
    }

    override suspend fun setNudge(nudge: UpdateNudge) = write(LocalStateKeys.UPDATE_NUDGE, "${nudge.versionCode}:${nudge.at}")

    override suspend fun awaitingPermission(): Int? = read(LocalStateKeys.UPDATE_AWAITING_PERMISSION)?.toIntOrNull()

    override suspend fun setAwaitingPermission(versionCode: Int?) =
        write(LocalStateKeys.UPDATE_AWAITING_PERMISSION, versionCode?.toString())
}
