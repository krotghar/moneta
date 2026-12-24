package app.moneta.connector.tool

import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Ошибка инструмента: [message] уходит пользователю как есть. */
internal class ToolError(message: String) : Exception(message)

/** Описание параметров инструмента: из него строится JSON Schema. */
internal class InputBuilder {
    private val properties = linkedMapOf<String, JsonObject>()
    private val required = mutableListOf<String>()

    fun text(name: String, description: String, required: Boolean = false) = add(name, "string", description, required)

    /** Сумма без валюты: "1200" или "1200.50". */
    fun amount(name: String, description: String, required: Boolean = false) = add(name, "string", description, required)

    fun date(name: String, description: String, required: Boolean = false) =
        add(name, "string", "$description (YYYY-MM-DD)", required)

    fun month(name: String, description: String, required: Boolean = false) =
        add(name, "string", "$description (YYYY-MM)", required)

    fun flag(name: String, description: String, required: Boolean = false) = add(name, "boolean", description, required)

    fun integer(name: String, description: String, required: Boolean = false) = add(name, "integer", description, required)

    fun choice(name: String, values: List<String>, description: String, required: Boolean = false) =
        add(name, "string", description, required, buildJsonArray { values.forEach { add(it) } })

    /** Список строк, например метки. */
    fun list(name: String, description: String, required: Boolean = false) =
        add(name, "array", description, required, items = buildJsonObject { put("type", "string") })

    fun build(): ToolSchema = ToolSchema(properties = JsonObject(properties), required = required.toList())

    private fun add(
        name: String,
        type: String,
        description: String,
        isRequired: Boolean,
        values: JsonArray? = null,
        items: JsonObject? = null,
    ) {
        properties[name] = buildJsonObject {
            put("type", type)
            put("description", description)
            if (values != null) put("enum", values)
            if (items != null) put("items", items)
        }
        if (isRequired) required += name
    }
}

/**
 * Параметры вызова. Незнакомый или пропущенный обязательный параметр — ошибка сразу, чтобы модель видела опечатку.
 * Чтения возвращают `null` для незаданного параметра; `require*` — для обязательных. «Не передан» и «передан
 * пустым» (`null`, пустая строка) различает [has]: второе в правках значит «очистить поле».
 */
internal class Args(raw: JsonObject, private val schema: ToolSchema) {
    private val values = raw

    init {
        val known = schema.properties?.keys.orEmpty()
        val unknown = values.keys - known
        if (unknown.isNotEmpty()) {
            val list = if (known.isEmpty()) "параметров у инструмента нет" else "известные: ${known.joinToString()}"
            throw ToolError("Неизвестный параметр «${cleanText(unknown.first())}»; $list")
        }
        schema.required.orEmpty().firstOrNull { values[it] == null || values[it] == JsonNull }?.let(::missing)
    }

    /** Передан ли параметр, пусть даже `null`. */
    fun has(name: String): Boolean = name in values

    /** Пустой список — пустой список, а не `null`: им очищают. */
    fun list(name: String): List<String>? {
        val value = values[name] ?: return null
        if (value == JsonNull) return null
        val items = value as? JsonArray ?: throw ToolError("Параметр «$name» — список строк")
        return items.map {
            (it as? JsonPrimitive)?.takeIf { item -> item.isString && item.content.isNotBlank() }?.content
                ?: throw ToolError("Параметр «$name» — список непустых строк")
        }
    }

    fun text(name: String): String? = primitive(name)?.content?.takeIf { it.isNotBlank() }

    fun requireText(name: String): String = text(name) ?: missing(name)

    fun amount(name: String, currency: CurrencyCode, allowZero: Boolean = false, allowNegative: Boolean = false): Money? =
        primitive(name)?.let { parseAmount(it.content, currency, allowZero, allowNegative) }

    fun requireAmount(name: String, currency: CurrencyCode, allowZero: Boolean = false, allowNegative: Boolean = false): Money =
        amount(name, currency, allowZero, allowNegative) ?: missing(name)

    fun date(name: String): LocalDate? = text(name)?.let(::parseDate)

    fun requireDate(name: String): LocalDate = date(name) ?: missing(name)

    fun month(name: String): YearMonth? = text(name)?.let(::parseMonth)

    fun requireMonth(name: String): YearMonth = month(name) ?: missing(name)

    fun flag(name: String, default: Boolean = false): Boolean = primitive(name)?.let {
        it.content.toBooleanStrictOrNull() ?: throw ToolError("Параметр «$name» — true или false")
    } ?: default

    fun integer(name: String): Int? = primitive(name)?.let {
        it.content.toIntOrNull() ?: throw ToolError("Параметр «$name» — целое число")
    }

    fun choice(name: String): String? = text(name)?.also { value ->
        val allowed = schema.properties?.get(name)?.jsonObject?.get("enum")?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
        if (value !in allowed) throw ToolError("Параметр «$name» — одно из: ${allowed.joinToString()}")
    }

    fun requireChoice(name: String): String = choice(name) ?: missing(name)

    private fun primitive(name: String): JsonPrimitive? {
        val value = values[name] ?: return null
        if (value == JsonNull) return null
        return value as? JsonPrimitive ?: throw ToolError("Параметр «$name» — простое значение")
    }

    private fun missing(name: String): Nothing = throw ToolError("Не задан параметр «$name»")
}
