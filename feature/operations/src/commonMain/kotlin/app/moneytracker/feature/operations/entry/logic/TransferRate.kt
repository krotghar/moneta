package app.moneytracker.feature.operations.entry.logic

import app.moneytracker.core.designsystem.format.AmountSign
import app.moneytracker.core.designsystem.format.currencySymbol
import app.moneytracker.core.designsystem.format.formatAmount
import app.moneytracker.core.designsystem.format.formatRate
import app.moneytracker.core.model.money.CurrencyMinorUnits
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.money.Money
import kotlin.math.abs

private const val NBSP = '\u00A0'

internal object TransferRate {

    const val SUFFIX = " · курс из ваших сумм"

    /**
     * Rate implied by the two typed amounts, written for one unit of the currency that costs more:
     * `1 $ = 387,50 ֏`. `null` while an amount is empty or the currencies are the same.
     */
    fun text(from: Money, to: Money): String? {
        val (rate, fromCostsMore) = rateOf(from, to) ?: return null
        val (unit, other) = if (fromCostsMore) from.currency to to.currency else to.currency to from.currency
        return "1$NBSP${currencySymbol(unit)} = ${formatRate(rate)}$NBSP${currencySymbol(other)}"
    }

    /** Only the number of the rate of [text]: `387,50`; `null` in the same cases. */
    fun number(from: Money, to: Money): String? = rateOf(from, to)?.let { formatRate(it.first) }

    /** The rate and whether the unit of the [from] currency is the dearer one; `null` as in [text]. */
    private fun rateOf(from: Money, to: Money): Pair<FixedDecimal, Boolean>? {
        if (from.currency == to.currency || from.amountMinor <= 0 || to.amountMinor <= 0) return null
        val toWhole = multiplyOrNull(to.amountMinor, pow10(CurrencyMinorUnits.of(from.currency))) ?: return null
        val fromWhole = multiplyOrNull(from.amountMinor, pow10(CurrencyMinorUnits.of(to.currency))) ?: return null
        val fromCostsMore = toWhole >= fromWhole
        val rate = if (fromCostsMore) FixedDecimal.ofRatio(toWhole, fromWhole) else FixedDecimal.ofRatio(fromWhole, toWhole)
        return rate to fromCostsMore
    }

    /** Hint under the second field: what the rate of the day would give and how far the typed amount is from it. */
    fun dayHint(to: Money?, dayConverted: Money?): String? {
        if (dayConverted == null) return null
        val head = "По курсу дня вышло бы ${formatAmount(dayConverted, AmountSign.None)}"
        if (to == null) return head
        val difference = abs(to.amountMinor - dayConverted.amountMinor)
        if (difference == 0L) return head
        return "$head — разница ${formatAmount(Money(difference, dayConverted.currency), AmountSign.None)}"
    }

    private fun pow10(power: Int): Long {
        var result = 1L
        repeat(power) { result *= 10 }
        return result
    }

    private fun multiplyOrNull(a: Long, b: Long): Long? =
        if (a > Long.MAX_VALUE / b) null else a * b
}
