package app.moneta.feature.operations.ios

import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.feature.operations.entry.logic.AmountExpression
import app.moneta.feature.operations.entry.logic.AmountOperator
import app.moneta.feature.operations.entry.logic.AmountResult

/** The typed amount as the entry shows it on iOS: [sum] — the result under an expression, `null` for a plain number. */
internal class TypedAmount(val ready: Boolean, val sum: String?)

/** Reads the amount back from [display] of an [AmountExpression]; [code] is `null` while no account is chosen. */
internal fun typedAmount(display: String, code: CurrencyCode?): TypedAmount {
    if (code == null) return TypedAmount(ready = false, sum = null)
    val plain = display.removePrefix("+").filter { it.isDigit() || it == ',' || it == '+' || it == MINUS }
    val operators = plain.filter { it == '+' || it == MINUS }.map { if (it == '+') AmountOperator.Plus else AmountOperator.Minus }
    val result = AmountExpression(plain.split('+', MINUS), operators).evaluate(CurrencyMinorUnits.of(code)) as? AmountResult.Value
    val sum = result?.takeIf { operators.isNotEmpty() }?.let { "= ${formatAmount(it.minor, code, AmountSign.None)}" }
    return TypedAmount(ready = result != null, sum = sum)
}

private const val MINUS = '\u2212'
