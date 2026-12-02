package app.moneta.sync.protocol.merge

import app.moneta.sync.protocol.entity.EntitySchema
import kotlinx.serialization.json.JsonElement

/** [changedFields] пуст — слияние ничего не поменяло, ревизию повышать не нужно. */
data class MergeResult(val record: SyncRecord, val changedFields: Set<String>)

/**
 * Слияние записи по полям: побеждает поле с большей меткой [app.moneta.sync.protocol.Hlc].
 * Атомарные группы и группа формы сливаются целиком. Функция чистая, без часов.
 */
object RecordMerge {

    fun merge(stored: SyncRecord?, incoming: SyncRecord, schema: EntitySchema): MergeResult {
        if (stored == null) return MergeResult(incoming, incoming.fields.keys)

        val a = stored.fields
        val b = incoming.fields
        val merged = LinkedHashMap<String, FieldValue>()
        for (name in a.keys + b.keys) merged[name] = pickField(a[name], b[name])

        for (group in schema.atomicGroups) {
            if (hasAll(a, group) && hasAll(b, group)) takeGroup(merged, group, a, b)
        }

        val shape = schema.shapeGroup
        if (shape != null && hasAll(a, shape) && hasAll(b, shape)) {
            val values = shape.associateWith { merged.getValue(it).v }
            if (!schema.isShapeConsistent(values)) takeGroup(merged, shape, a, b)
        }

        val changed = merged.filter { (name, value) -> a[name] != value }.keys
        val record = SyncRecord(
            type = stored.type,
            id = stored.id,
            fields = merged,
            createdAt = stored.createdAt ?: incoming.createdAt,
            authorId = stored.authorId ?: incoming.authorId,
            revision = stored.revision,
        )
        return MergeResult(record, changed)
    }

    private fun hasAll(fields: Map<String, FieldValue>, group: Set<String>) = group.all { it in fields }

    private fun pickField(x: FieldValue?, y: FieldValue?): FieldValue {
        if (x == null) return y!!
        if (y == null) return x
        val byTs = x.t.compareTo(y.t)
        return when {
            byTs > 0 -> x
            byTs < 0 -> y
            canonical(x.v) >= canonical(y.v) -> x
            else -> y
        }
    }

    private fun takeGroup(
        merged: MutableMap<String, FieldValue>,
        group: Set<String>,
        a: Map<String, FieldValue>,
        b: Map<String, FieldValue>,
    ) {
        val names = group.sorted()
        val maxA = names.maxOf { a.getValue(it).t }
        val maxB = names.maxOf { b.getValue(it).t }
        val winner = when {
            maxA > maxB -> a
            maxA < maxB -> b
            signature(a, names) >= signature(b, names) -> a
            else -> b
        }
        for (name in names) merged[name] = winner.getValue(name)
    }

    /** Метки и значения группы одной строкой: тай-брейк не зависит от порядка сторон. */
    private fun signature(side: Map<String, FieldValue>, names: List<String>): String =
        names.joinToString("|") { "${side.getValue(it).t}=${canonical(side.getValue(it).v)}" }

    private fun canonical(value: JsonElement): String = value.toString()
}
