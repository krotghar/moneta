package app.moneta.feature.budget.ui

import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum
import app.moneta.feature.budget.state.EnvelopeGroupUi
import app.moneta.feature.budget.state.EnvelopeRole
import app.moneta.feature.budget.state.EnvelopeUi

/**
 * Caption variants of an envelope row, from the full one to the shortest: «расход 98 600 из 110 000», then «расход 98 600». An archived envelope with money is marked «в архиве · » in front of each variant.
 * Amounts have no minor units. The row shows the first variant that fits in one line, a number is never cut.
 */
internal fun envelopeCaptionVariants(envelope: EnvelopeUi): List<String> {
    val currency = envelope.allocated.total.currency
    val spent = -envelope.activity.lines.map { it.amount }.filter { it.amountMinor < 0 }.sum(currency)
    val carry = envelope.carryover?.total
    val allocated = envelope.allocated.total
    val prefix = if (envelope.archived) "в архиве · " else ""
    val gave = envelope.covered?.total?.takeIf { envelope.role == EnvelopeRole.Pool && it.amountMinor < 0 }
    val variants = if (gave != null) {
        listOf("покрыл перерасход · ${formatAmount(-gave, AmountSign.None, wholeUnits = true)}")
    } else if (spent.isZero && carry != null && carry.amountMinor > 0) {
        val head = "перенос ${formatAmount(carry, AmountSign.None, wholeUnits = true)}"
        listOf("$head + ${formatAmount(allocated, AmountSign.Auto, wholeUnits = true)}", head)
    } else {
        val head = "расход ${formatAmount(spent, AmountSign.None, wholeUnits = true)}"
        listOf("$head из ${formatAmount(allocated, AmountSign.Auto, wholeUnits = true)}", head)
    }
    return variants.map { prefix + it }
}

/** Caption of a group row: «расход 10 500 из 14 000», then «расход 10 500». */
internal fun groupCaptionVariants(group: EnvelopeGroupUi): List<String> {
    val head = "расход ${formatAmount(group.spent, AmountSign.None, wholeUnits = true)}"
    return listOf("$head из ${formatAmount(group.allocated, AmountSign.Auto, wholeUnits = true)}", head)
}
