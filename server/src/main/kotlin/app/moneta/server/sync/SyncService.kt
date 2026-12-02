package app.moneta.server.sync

import app.moneta.server.auth.DevicePrincipal
import app.moneta.server.auth.TokenHasher
import app.moneta.server.db.Db
import app.moneta.server.db.JsonText
import app.moneta.server.db.query
import app.moneta.server.db.update
import app.moneta.server.millis
import app.moneta.server.ts
import app.moneta.sync.protocol.Hlc
import app.moneta.sync.protocol.api.PullResponse
import app.moneta.sync.protocol.api.PushResponse
import app.moneta.sync.protocol.api.RejectReason
import app.moneta.sync.protocol.api.Rejection
import app.moneta.sync.protocol.api.SyncJson
import app.moneta.sync.protocol.api.SyncLimits
import app.moneta.sync.protocol.entity.EntitySchemas
import app.moneta.sync.protocol.entity.validate
import app.moneta.sync.protocol.entity.validateNew
import app.moneta.sync.protocol.merge.EntityType
import app.moneta.sync.protocol.merge.FieldValue
import app.moneta.sync.protocol.merge.RecordMerge
import app.moneta.sync.protocol.merge.SyncRecord
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.sql.Connection
import java.util.UUID
import kotlin.time.Clock

private const val CLAMPED_RETENTION_MILLIS = 30L * 24 * 3_600_000

private val fieldsSerializer = MapSerializer(String.serializer(), FieldValue.serializer())

class SyncService(private val db: Db, private val clock: Clock) {

    suspend fun push(principal: DevicePrincipal, records: List<SyncRecord>): PushResponse = db.inTx { c ->
        val now = clock.millis()
        var revision = c.query("select revision from family where id = ? for update", principal.familyId) { it.getLong(1) }.single()
        c.update(
            "delete from sync_clamped where family_id = ? and created_at < ?",
            principal.familyId, ts(now - CLAMPED_RETENTION_MILLIS),
        )
        var accepted = 0
        var unchanged = 0
        var clamped = 0
        val rejected = mutableListOf<Rejection>()
        for (incoming in records) {
            val schema = EntitySchemas.of(incoming.type)
            val error = schema.validate(incoming)
            if (error != null) {
                rejected += Rejection(incoming.type, incoming.id, error.reason, error.detail)
                continue
            }
            val stored = load(c, principal.familyId, incoming.type, incoming.id)
            if (stored == null && (incoming.createdAt == null || incoming.authorId == null)) {
                rejected += Rejection(incoming.type, incoming.id, RejectReason.MISSING_META, "createdAt and authorId are required")
                continue
            }
            val newError = if (stored == null) schema.validateNew(incoming.fields) else null
            if (newError != null) {
                rejected += Rejection(incoming.type, incoming.id, newError.reason, newError.detail)
                continue
            }
            val clamp = clampFuture(c, principal.familyId, incoming, now)
            clamped += clamp.newlyClamped.size
            val safe = clamp.record
            val result = RecordMerge.merge(stored, safe, schema)
            for ((name, info) in clamp.newlyClamped) {
                c.update(
                    """insert into sync_clamped (family_id, entity_type, record_id, field, original_t, value_hash, clamped_t, created_at)
                       values (?, ?, ?, ?, ?, ?, ?, ?) on conflict do nothing""",
                    principal.familyId, incoming.type.name, incoming.id, name, info.original.toString(), info.hash,
                    info.clamped.toString(), ts(now),
                )
            }
            if (result.changedFields.isEmpty()) {
                unchanged++
                continue
            }
            revision++
            val merged = result.record
            c.update(
                """insert into sync_record (family_id, entity_type, record_id, fields, created_at, author_id, revision, updated_at)
                   values (?, ?, ?, ?::jsonb, ?, ?, ?, ?)
                   on conflict (family_id, entity_type, record_id)
                   do update set fields = excluded.fields, revision = excluded.revision, updated_at = excluded.updated_at""",
                principal.familyId, merged.type.name, merged.id, JsonText(encodeFields(merged.fields)),
                merged.createdAt, merged.authorId, revision, ts(now),
            )
            c.update(
                "insert into sync_change (family_id, revision, device_id, entity_type, record_id, fields, received_at) values (?, ?, ?, ?, ?, ?::jsonb, ?)",
                principal.familyId, revision, principal.deviceId, merged.type.name, merged.id,
                JsonText(encodeFields(merged.fields.filterKeys { it in result.changedFields })), ts(now),
            )
            accepted++
        }
        c.update("update family set revision = ? where id = ?", revision, principal.familyId)
        PushResponse(accepted, unchanged, clamped, rejected, revision, now)
    }

    suspend fun pull(principal: DevicePrincipal, after: Long, limit: Int): PullResponse = db.inTx { c ->
        val rows = c.query(
            """select entity_type, record_id, fields, created_at, author_id, revision from sync_record
               where family_id = ? and revision > ? order by revision limit ?""",
            principal.familyId, after, limit + 1,
        ) { rs ->
            SyncRecord(
                EntityType.valueOf(rs.getString(1)), rs.getString(2), decodeFields(rs.getString(3)),
                rs.getLong(4), rs.getString(5), rs.getLong(6),
            )
        }
        val page = rows.take(limit)
        PullResponse(page, page.lastOrNull()?.revision ?: after, rows.size > limit, clock.millis())
    }

    private fun load(c: Connection, familyId: UUID, type: EntityType, id: String): SyncRecord? = c.query(
        "select fields, created_at, author_id, revision from sync_record where family_id = ? and entity_type = ? and record_id = ?",
        familyId, type.name, id,
    ) { rs -> SyncRecord(type, id, decodeFields(rs.getString(1)), rs.getLong(2), rs.getString(3), rs.getLong(4)) }.firstOrNull()

    private class ClampInfo(val original: Hlc, val hash: String, val clamped: Hlc)

    private class Clamp(val record: SyncRecord, val newlyClamped: Map<String, ClampInfo>)

    /**
     * Метки дальше `serverNow + 5 мин` зажимаются до `serverNow` (счётчик и node сохраняются). Исходная метка, хеш
     * значения и выданная зажатая метка запоминаются в `sync_clamped` на 30 суток. Любое входящее поле, совпавшее
     * с запомненным (поле, исходная метка, значение), получает ту же выданную метку: повтор пачки — no-op и не
     * затирает более позднюю правку другого устройства, даже когда исходная метка уже не «из будущего»; другие
     * поля той же группы при этом сливаются как обычно (новая правка применяется).
     */
    private fun clampFuture(c: Connection, familyId: UUID, record: SyncRecord, now: Long): Clamp {
        val limit = now + SyncLimits.CLOCK_SKEW_CLAMP_MILLIS
        val known = c.query(
            "select field, original_t, value_hash, clamped_t from sync_clamped where family_id = ? and entity_type = ? and record_id = ?",
            familyId, record.type.name, record.id,
        ) { Triple(it.getString(1), it.getString(2), it.getString(3)) to it.getString(4) }.toMap()
        if (known.isEmpty() && record.fields.values.none { it.t.wallMillis > limit }) return Clamp(record, emptyMap())
        val newly = mutableMapOf<String, ClampInfo>()
        val fields = record.fields.mapValues { (name, value) ->
            val hash = valueHash(value)
            val remembered = known[Triple(name, value.t.toString(), hash)]
            when {
                remembered != null -> FieldValue(value.v, Hlc.parse(remembered))
                value.t.wallMillis > limit -> {
                    val clampedT = Hlc(now, value.t.counter, value.t.node)
                    newly[name] = ClampInfo(value.t, hash, clampedT)
                    FieldValue(value.v, clampedT)
                }
                else -> value
            }
        }
        return Clamp(record.copy(fields = fields), newly)
    }

    private fun valueHash(value: FieldValue): String =
        TokenHasher.hash(value.v.toString()).joinToString("") { "%02x".format(it) }

    private fun encodeFields(fields: Map<String, FieldValue>): String = SyncJson.encodeToString(fieldsSerializer, fields)

    private fun decodeFields(text: String): Map<String, FieldValue> = SyncJson.decodeFromString(fieldsSerializer, text)
}
