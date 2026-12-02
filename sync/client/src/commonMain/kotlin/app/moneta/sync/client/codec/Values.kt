package app.moneta.sync.client.codec

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** Conversions between database columns and protocol values (`protocol.md` §4). */
internal object V {
    fun str(value: String?): JsonElement = value?.let(::JsonPrimitive) ?: JsonNull
    fun long(value: Long?): JsonElement = value?.let(::JsonPrimitive) ?: JsonNull
    fun bool(value: Long?): JsonElement = value?.let { JsonPrimitive(it != 0L) } ?: JsonNull
    fun date(value: Long?): JsonElement = value?.let { JsonPrimitive(dateText(it)) } ?: JsonNull
    fun month(value: Long?): JsonElement = value?.let { JsonPrimitive(monthText(it)) } ?: JsonNull
    fun weekdays(value: String?): JsonElement =
        JsonArray(value?.split(',')?.filter { it.isNotBlank() }?.map { it.trim().toInt() }?.sorted()?.map(::JsonPrimitive).orEmpty())
    fun ids(values: List<String>): JsonElement = JsonArray(values.sorted().distinct().map(::JsonPrimitive))

    fun dateText(db: Long): String {
        val y = db / 10_000
        val m = (db / 100) % 100
        val d = db % 100
        return "${y.toString().padStart(4, '0')}-${m.toString().padStart(2, '0')}-${d.toString().padStart(2, '0')}"
    }

    fun monthText(db: Long): String = "${(db / 100).toString().padStart(4, '0')}-${(db % 100).toString().padStart(2, '0')}"

    fun dbDate(text: String): Long = text.substring(0, 4).toLong() * 10_000 + text.substring(5, 7).toLong() * 100 + text.substring(8, 10).toLong()
    fun dbMonth(text: String): Long = text.substring(0, 4).toLong() * 100 + text.substring(5, 7).toLong()
}

/** Typed access to a full field map; a missing or `null` value reads as `null`. */
internal class Fields(private val values: Map<String, JsonElement>) {
    private fun prim(name: String): JsonPrimitive? = values[name]?.takeUnless { it is JsonNull }?.jsonPrimitive

    fun str(name: String): String? = prim(name)?.content
    fun long(name: String): Long? = prim(name)?.longOrNull
    fun bool(name: String): Long? = prim(name)?.booleanOrNull?.let { if (it) 1L else 0L }
    fun date(name: String): Long? = str(name)?.let(V::dbDate)
    fun month(name: String): Long? = str(name)?.let(V::dbMonth)
    fun weekdays(name: String): String? =
        (values[name] as? JsonArray)?.map { it.jsonPrimitive.content.toInt() }?.sorted()?.takeIf { it.isNotEmpty() }?.joinToString(",")
    fun ids(name: String): List<String> = (values[name] as? JsonArray)?.map { it.jsonPrimitive.content }.orEmpty()

    fun reqStr(name: String): String = str(name) ?: error("Field '$name' is missing")
    fun reqLong(name: String): Long = long(name) ?: error("Field '$name' is missing")
    fun reqDate(name: String): Long = date(name) ?: error("Field '$name' is missing")
    fun reqMonth(name: String): Long = month(name) ?: error("Field '$name' is missing")
}
