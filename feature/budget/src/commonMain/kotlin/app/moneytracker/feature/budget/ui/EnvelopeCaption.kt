package app.moneytracker.feature.budget.ui

import app.moneytracker.core.designsystem.format.AmountSign
import app.moneytracker.core.designsystem.format.formatAmount
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.money.sum
import app.moneytracker.feature.budget.state.EnvelopeUi

/**
 * Caption variants of an envelope row, from the full one to the shortest: «расход 98 600 из 110 000», then «расход 98 600».
 * Amounts have no minor units. The row shows the first variant that fits in one line, a number is never cut.
 */
internal fun envelopeCaptionVariants(envelope: EnvelopeUi): List<String> {
    val currency = envelope.allocated.total.currency
    val spent = -envelope.activity.lines.map { it.amount }.filter { it.amountMinor < 0 }.sum(currency)
    val carry = envelope.carryover?.total
    val allocated = envelope.allocated.total
    return if (spent.isZero && carry != null && carry.amountMinor > 0) {
        val head = "перенос ${formatAmount(carry, AmountSign.None, wholeUnits = true)}"
        listOf("$head + ${formatAmount(allocated, AmountSign.Auto, wholeUnits = true)}", head)
    } else {
        val head = "расход ${formatAmount(spent, AmountSign.None, wholeUnits = true)}"
        listOf("$head из ${formatAmount(allocated, AmountSign.Auto, wholeUnits = true)}", head)
    }
}
