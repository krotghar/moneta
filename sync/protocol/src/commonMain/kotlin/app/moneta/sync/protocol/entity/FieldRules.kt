package app.moneta.sync.protocol.entity

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/** Проверка значения поля (не `null`): формат, диапазон, строгие типы (число в кавычках — не число). */
typealias FieldRule = (JsonElement) -> Boolean

internal fun JsonElement?.isNullish(): Boolean = this == null || this is JsonNull

internal fun JsonElement.stringValue(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

internal fun JsonElement.literalValue(): String? =
    (this as? JsonPrimitive)?.takeIf { !it.isString && this !is JsonNull }?.content

internal fun JsonElement?.longValue(): Long? = this?.literalValue()?.toLongOrNull()

internal fun isUuid(s: String): Boolean =
    s.length == 36 && s.withIndex().all { (i, c) ->
        if (i == 8 || i == 13 || i == 18 || i == 23) c == '-' else c in '0'..'9' || c in 'a'..'f'
    }

private fun isLeap(year: Int) = year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)

private fun daysIn(year: Int, month: Int): Int = when (month) {
    2 -> if (isLeap(year)) 29 else 28
    4, 6, 9, 11 -> 30
    else -> 31
}

internal fun isMonth(s: String): Boolean =
    s.length == 7 && s[4] == '-' && s.withIndex().all { (i, c) -> i == 4 || c in '0'..'9' } &&
        s.substring(5).toInt() in 1..12

internal fun isDate(s: String): Boolean {
    if (s.length != 10 || s[4] != '-' || s[7] != '-') return false
    if (!s.withIndex().all { (i, c) -> i == 4 || i == 7 || c in '0'..'9' }) return false
    val month = s.substring(5, 7).toInt()
    if (month !in 1..12) return false
    return s.substring(8).toInt() in 1..daysIn(s.substring(0, 4).toInt(), month)
}

internal fun isCurrency(s: String): Boolean = s.length == 3 && s.all { it in 'A'..'Z' }

internal object Rules {
    val text: FieldRule = { it.stringValue() != null }
    val nonBlankText: FieldRule = { it.stringValue()?.isNotBlank() == true }
    val uuid: FieldRule = { it.stringValue()?.let(::isUuid) == true }
    val date: FieldRule = { it.stringValue()?.let(::isDate) == true }
    val month: FieldRule = { it.stringValue()?.let(::isMonth) == true }
    val currency: FieldRule = { it.stringValue()?.let(::isCurrency) == true }
    val long: FieldRule = { it.longValue() != null }
    val positiveLong: FieldRule = { (it.longValue() ?: 0) > 0 }
    val anyInt: FieldRule = { it.literalValue()?.toIntOrNull() != null }
    val positiveInt: FieldRule = { (it.literalValue()?.toIntOrNull() ?: 0) > 0 }
    val bool: FieldRule = { it.literalValue().let { v -> v == "true" || v == "false" } }
    val monthDay: FieldRule = { (it.literalValue()?.toIntOrNull() ?: 0) in 1..31 }

    fun oneOf(vararg values: String): FieldRule = { it.stringValue() in values }

    /** Список UUID: отсортирован по возрастанию, без повторов (нормальная форма — слияние сравнивает значения целиком). */
    val sortedUuids: FieldRule = { value ->
        val items = (value as? JsonArray)?.map { it.stringValue() }
        items != null && items.all { it != null && isUuid(it) } && items.zipWithNext().all { (a, b) -> a!! < b!! }
    }

    /** ISO-номера дней недели 1..7 по возрастанию, без повторов. */
    val weekdays: FieldRule = { value ->
        val items = (value as? JsonArray)?.map { it.literalValue()?.toIntOrNull() }
        items != null && items.all { it != null && it in 1..7 } && items.zipWithNext().all { (a, b) -> a!! < b!! }
    }
}

internal object Enums {
    val accountType = Rules.oneOf("CASH", "CARD", "BANK_ACCOUNT", "DEPOSIT", "LOAN")
    val paymentSystem = Rules.oneOf("VISA", "MASTERCARD")
    val loanPaymentKind = Rules.oneOf("ANNUITY", "DIFFERENTIATED")
    val categoryKind = Rules.oneOf("EXPENSE", "INCOME", "BOTH")
    val conversionSource = Rules.oneOf("BANK_CARD", "BANK_NONCASH", "CBA", "MARKET", "MANUAL", "IMPORT")
    val externalSource = Rules.oneOf("ZENMONEY")
    val periodUnit = Rules.oneOf("DAY", "WEEK", "MONTH", "YEAR")
    val goalType = Rules.oneOf("MONTHLY_AMOUNT", "TARGET_AMOUNT", "TARGET_BY_DATE")
    val operationKind = Rules.oneOf("EXPENSE", "INCOME", "TRANSFER", "DEBT")
    val occurrenceState = Rules.oneOf("POSTED", "SKIPPED")
    val bank = Rules.oneOf(
        "ACBA", "AMERIABANK", "ARARATBANK", "ARDSHINBANK", "ARMSWISSBANK", "ARTSAKHBANK", "BIBLOS", "CONVERSE",
        "EVOCABANK", "FAST_BANK", "HAYBUSINESSBANK", "ARMECONOMBANK", "IDBANK", "INECOBANK", "MELLAT", "UNIBANK",
        "VTB_ARMENIA",
    )
}
