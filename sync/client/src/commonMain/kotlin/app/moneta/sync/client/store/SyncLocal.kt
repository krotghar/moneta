package app.moneta.sync.client.store

import app.moneta.core.database.LocalStateKeys
import app.moneta.core.database.SyncQueries
import app.moneta.sync.client.engine.FieldRevisions

/** Device-local sync settings in `local_state`: not synced and not part of a backup. */
internal class SyncLocal(private val q: SyncQueries) {
    fun get(key: String): String? = q.selectLocalValue(key).executeAsOneOrNull()

    fun set(key: String, value: String?) {
        if (value == null) q.deleteLocalValue(key) else q.upsertLocalValue(key, value)
    }

    var serverUrl: String?
        get() = get(SERVER_URL)
        set(value) = set(SERVER_URL, value)
    var familyId: String?
        get() = get(FAMILY_ID)
        set(value) = set(FAMILY_ID, value)
    var deviceId: String?
        get() = get(DEVICE_ID)
        set(value) = set(DEVICE_ID, value)
    var memberId: String?
        get() = get(MEMBER_ID)
        set(value) = set(MEMBER_ID, value)
    var role: String?
        get() = get(ROLE)
        set(value) = set(ROLE, value)
    var cursor: Long
        get() = get(CURSOR)?.toLongOrNull() ?: 0
        set(value) = set(CURSOR, value.toString())
    var ratesCursor: Long
        get() = get(RATES_CURSOR)?.toLongOrNull() ?: 0
        set(value) = set(RATES_CURSOR, value.toString())
    var lastHlc: String?
        get() = get(LAST_HLC)
        set(value) = set(LAST_HLC, value)
    var state: String?
        get() = get(STATE)
        set(value) = set(STATE, value)
    var lastSyncAt: Long?
        get() = get(LAST_SYNC_AT)?.toLongOrNull()
        set(value) = set(LAST_SYNC_AT, value?.toString())
    var pullScope: String?
        get() = get(PULL_SCOPE)
        set(value) = set(PULL_SCOPE, value)
    var appliedFieldsRevision: Int
        get() = get(FIELDS_REVISION)?.toIntOrNull() ?: if (familyId == null) FieldRevisions.CURRENT else 0
        set(value) = set(FIELDS_REVISION, value.toString())
    /** Records the repair after an update has yet to reach, as they could not be written; `null` — it has not run at all. */
    var repairLeft: Set<String>?
        get() = get(REPAIR_LEFT)?.let { text -> text.split('\n').filter { it.isNotEmpty() }.toSet() } ?: emptySet<String>().takeIf { familyId == null }
        set(value) = set(REPAIR_LEFT, value?.joinToString("\n"))
    var familyJson: String?
        get() = get(FAMILY_JSON)
        set(value) = set(FAMILY_JSON, value)
    var authorId: String?
        get() = get(LocalStateKeys.AUTHOR_ID)
        set(value) = set(LocalStateKeys.AUTHOR_ID, value)

    /** Forgets the family; the server address stays for the next join. */
    fun clearFamily() {
        listOf(FAMILY_ID, DEVICE_ID, MEMBER_ID, ROLE, CURSOR, RATES_CURSOR, STATE, LAST_SYNC_AT, FAMILY_JSON, PULL_SCOPE, FIELDS_REVISION, REPAIR_LEFT).forEach { set(it, null) }
    }

    companion object {
        const val SERVER_URL = "sync.server_url"
        const val FAMILY_ID = "sync.family_id"
        const val DEVICE_ID = "sync.device_id"
        const val MEMBER_ID = "sync.member_id"
        const val ROLE = "sync.role"
        const val CURSOR = "sync.cursor"
        const val RATES_CURSOR = "sync.rates_cursor"
        const val LAST_HLC = "sync.last_hlc"
        const val STATE = "sync.state"
        const val LAST_SYNC_AT = "sync.last_sync_at"
        const val FAMILY_JSON = "sync.family"
        const val PULL_SCOPE = "sync.pull_scope"
        const val FIELDS_REVISION = "sync.fieldsRevision"
        const val REPAIR_LEFT = "sync.repairLeft"
    }
}
