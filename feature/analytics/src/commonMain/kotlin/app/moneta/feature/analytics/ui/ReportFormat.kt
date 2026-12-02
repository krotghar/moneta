package app.moneta.feature.analytics.ui

import app.moneta.core.analytics.report.Delta
import app.moneta.core.designsystem.component.DeltaValue
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.YearMonth
import kotlinx.datetime.plus
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private const val NBSP = ' '
internal const val MINUS = '−'

/** Report sums are whole: «28 900 ֏», «−1 200 ֏», with [sign] «+7 300 ֏». */
internal fun Money.text(sign: AmountSign = AmountSign.Auto): String = formatAmount(this, sign, wholeUnits = true)

/** The same without the currency sign: «28 900», «+8 700». */
internal fun Money.number(sign: AmountSign = AmountSign.Auto): String = text(sign).substringBeforeLast(NBSP)

/** The exact amount without the currency sign: «3,49». */
internal fun Money.exactNumber(): String = formatAmount(this, AmountSign.None).substringBeforeLast(NBSP)

/** The currency sign of the report sums: «֏», «$». */
internal fun CurrencyCode.sign(): String = Money(0, this).text().substringAfterLast(NBSP)

internal fun Money.abs(): Money = if (amountMinor < 0) Money(-amountMinor, currency) else this

/** Minor units in one unit of [currency]: 100 for cents. */
internal fun unitMinor(currency: CurrencyCode): Long {
    var unit = 1L
    repeat(CurrencyMinorUnits.of(currency)) { unit *= 10 }
    return unit
}

/** Whole units for the charts (half away from zero). */
internal fun Money.whole(): Long {
    val unit = unitMinor(currency)
    val magnitude = (abs(amountMinor) + unit / 2) / unit
    return if (amountMinor < 0) -magnitude else magnitude
}

/** [count] months later (earlier when negative). */
internal fun YearMonth.shiftedBy(count: Int): YearMonth = plus(count, DateTimeUnit.MONTH)

/** A net expense as the feed writes it: spent «−3 600 ֏», refunds in excess «+1 500 ֏». */
internal fun Money.netExpenseText(): String =
    abs().text(if (amountMinor > 0) AmountSign.Minus else if (amountMinor < 0) AmountSign.Plus else AmountSign.None)

/** «8 %», «<1 %» for a share above zero that rounds to nothing. */
internal fun percentText(ratio: Double): String {
    val percent = (ratio * 100).roundToInt()
    return if (percent == 0 && ratio > 0) "<1\u00A0%" else "$percent\u00A0%"
}

/** «+8 %», «−3 %», «0 %». */
internal fun signedPercentText(ratio: Double): String {
    val percent = (ratio * 100).roundToInt()
    return when {
        percent > 0 -> "+$percent\u00A0%"
        percent < 0 -> "$MINUS${-percent}\u00A0%"
        else -> "0\u00A0%"
    }
}

/** «1,6» — one decimal with a comma. */
internal fun oneDecimal(value: Double): String {
    val tenths = (value * 10).roundToLong()
    val sign = if (tenths < 0) MINUS.toString() else ""
    return "$sign${abs(tenths) / 10},${abs(tenths) % 10}"
}

/**
 * The report delta as the design system draws it: «новая», «как было», or the signed difference — «+8 700»
 * ([withCurrency] «+8 700 ֏», [withPercent] «+7 300 ֏ (+34 %)»).
 */
internal fun Delta.toDeltaValue(withCurrency: Boolean = false, withPercent: Boolean = false): DeltaValue = when {
    isNew -> DeltaValue.New
    diff.amountMinor == 0L || diff.whole() == 0L -> DeltaValue.Same
    else -> {
        val amount = if (withCurrency) diff.text(AmountSign.Explicit) else diff.number(AmountSign.Explicit)
        val percent = ratio?.takeIf { withPercent }?.let { " (${signedPercentText(it)})" }.orEmpty()
        DeltaValue.Change(amount + percent, up = diff.amountMinor > 0)
    }
}
