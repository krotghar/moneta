package app.moneta.connector.tool

import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth

private const val MAX_TEXT = 300
private const val MAX_AMOUNT_CHARS = 30
private val AMOUNT = Regex("""[0-9]+(\.[0-9]+)?""")
private val DATE = Regex("""[0-9]{4}-[0-9]{2}-[0-9]{2}""")
private val MONTH = Regex("""[0-9]{4}-[0-9]{2}""")

/** Сумма наружу: `"1200.00 AMD"`. */
internal fun money(value: Money): String = "${value.toDecimalString()} ${value.currency.value}"

/**
 * Сумма из параметра: только цифры и точка, по умолчанию больше нуля; лишние знаки — ошибка, а не округление.
 * [allowZero] пропускает ноль, [allowNegative] — минус перед числом.
 */
internal fun parseAmount(text: String, currency: CurrencyCode, allowZero: Boolean = false, allowNegative: Boolean = false): Money {
    val unsigned = if (allowNegative) text.removePrefix("-") else text
    if (text.length > MAX_AMOUNT_CHARS || !AMOUNT.matches(unsigned)) {
        val kind = if (allowNegative) "число вида 1200, -1200 или 1200.50, без пробелов" else
            "положительное число вида 1200 или 1200.50, без пробелов и знака"
        throw ToolError("Сумма — $kind")
    }
    val digits = CurrencyMinorUnits.of(currency)
    if (text.substringAfter('.', "").length > digits) {
        throw ToolError("У валюты ${currency.value} знаков после точки не больше $digits")
    }
    val amount = try {
        Money.ofDecimal(text, currency)
    } catch (_: ArithmeticException) {
        throw ToolError("Сумма слишком большая")
    }
    if (amount.amountMinor == 0L && !allowZero) {
        throw ToolError(if (allowNegative) "Сумма не должна быть нулём" else "Сумма должна быть больше нуля")
    }
    return amount
}

internal fun parseDate(text: String): LocalDate =
    text.takeIf(DATE::matches)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        ?: throw ToolError("Дата — в виде YYYY-MM-DD")

internal fun parseMonth(text: String): YearMonth =
    text.takeIf(MONTH::matches)?.let { runCatching { YearMonth.parse(it) }.getOrNull() }
        ?: throw ToolError("Месяц — в виде YYYY-MM")

/**
 * Текст из базы перед выдачей: без управляющих и невидимых символов (Cc, Cf, кроме соединителя эмодзи U+200D),
 * переводы строк — пробелом, не длиннее [MAX_TEXT].
 */
internal fun cleanText(text: String): String {
    val clean = StringBuilder()
    text.codePoints().forEach { code ->
        val type = Character.getType(code).toByte()
        when {
            code == '\n'.code || code == '\t'.code || type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR ->
                clean.append(' ')
            code == 0x200D -> clean.appendCodePoint(code)
            type == Character.CONTROL || type == Character.FORMAT -> Unit
            else -> clean.appendCodePoint(code)
        }
    }
    if (clean.length <= MAX_TEXT) return clean.toString()
    var end = MAX_TEXT - 1
    if (clean[end - 1].isHighSurrogate()) end--
    return clean.substring(0, end) + "…"
}
