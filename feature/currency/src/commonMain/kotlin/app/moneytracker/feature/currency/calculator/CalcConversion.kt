package app.moneytracker.feature.currency.calculator

import app.moneytracker.core.designsystem.format.currencySymbol
import app.moneytracker.core.designsystem.format.groupThousands
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.CurrencyMinorUnits
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.rates.RatesCalendar
import com.ionspin.kotlin.bignum.integer.BigInteger

private const val NBSP = '\u00A0'
private const val MINUS = '−'
private const val DIVISION_BY_ZERO = "на ноль не делится"
private const val EXPRESSION_LIMIT = 28

/**
 * [value] of the source currency in the target one: `value × srcRate / dstRate`, rounded once to [decimals],
 * half away from zero. Rates are to AMD; AMD itself is `FixedDecimal.parse("1")`. The result is scaled by `10^decimals`.
 */
internal fun convert(value: Rational, srcRate: FixedDecimal, dstRate: FixedDecimal, decimals: Int): BigInteger =
    (value * Rational.of(BigInteger.fromLong(srcRate.scaled), BigInteger.fromLong(dstRate.scaled))).roundTo(decimals)

/** Drams and currencies without minor units are shown whole, the others with two decimals. */
internal fun rowDecimals(currency: CurrencyCode): Int =
    if (currency == RatesCalendar.AMD || CurrencyMinorUnits.of(currency) == 0) 0 else 2

/** `386 250 ֏`, `−91,82 €`: [scaled] is the amount multiplied by `10^decimals`. */
internal fun formatRowAmount(scaled: BigInteger, decimals: Int, currency: CurrencyCode): String {
    val digits = scaled.abs().toString().padStart(decimals + 1, '0')
    return buildString {
        if (scaled.isNegative) append(MINUS)
        append(groupThousands(digits.dropLast(decimals)))
        if (decimals > 0) append(',').append(digits.takeLast(decimals))
        append(NBSP).append(currencySymbol(currency))
    }
}

/** `1 $ = 0,9182 €`: below one four decimals, otherwise two. */
internal fun crossRateText(src: CurrencyCode, srcRate: FixedDecimal, dst: CurrencyCode, dstRate: FixedDecimal): String {
    val rate = Rational.of(BigInteger.fromLong(srcRate.scaled), BigInteger.fromLong(dstRate.scaled))
    val decimals = if (rate.num < rate.den) 4 else 2
    val digits = rate.roundTo(decimals).toString().padStart(decimals + 1, '0')
    val number = groupThousands(digits.dropLast(decimals)) + "," + digits.takeLast(decimals)
    return "1$NBSP${currencySymbol(src)} = $number$NBSP${currencySymbol(dst)}"
}

/** What the amount field shows: the typed number, the result once there is an operator, or the division-by-zero note. */
internal fun fieldValueText(expression: CalcExpression, result: CalcResult): String {
    if (result == CalcResult.DivisionByZero) return DIVISION_BY_ZERO
    if (!expression.hasOperator || result !is CalcResult.Value) {
        val operand = expression.operands.last()
        return if (operand.isEmpty()) "0" else operandText(operand)
    }
    val digits = result.value.roundTo(2).let { it.abs().toString().padStart(3, '0') to it.isNegative }
    val fraction = digits.first.takeLast(2)
    return buildString {
        if (digits.second) append(MINUS)
        append(groupThousands(digits.first.dropLast(2)))
        if (fraction != "00") append(',').append(fraction)
    }
}

/** `100 × 3 =` for the end of the label line; `null` while there is no operator. Longer than 28 chars keeps the tail after «…». */
internal fun expressionText(expression: CalcExpression): String? {
    if (!expression.hasOperator) return null
    val text = buildString {
        expression.operands.forEachIndexed { i, operand ->
            if (operand.isNotEmpty()) append(operandText(operand)).append(' ')
            if (i < expression.operators.size) append(expression.operators[i].symbol).append(' ')
        }
        append('=')
    }
    return if (text.length > EXPRESSION_LIMIT) "…" + text.takeLast(EXPRESSION_LIMIT - 1) else text
}

private fun operandText(operand: String): String {
    val negative = operand.startsWith(MINUS)
    val unsigned = operand.removePrefix(MINUS.toString())
    val comma = unsigned.indexOf(',')
    val whole = if (comma < 0) unsigned else unsigned.substring(0, comma)
    val tail = if (comma < 0) "" else unsigned.substring(comma)
    return (if (negative) MINUS.toString() else "") + groupThousands(whole) + tail
}
