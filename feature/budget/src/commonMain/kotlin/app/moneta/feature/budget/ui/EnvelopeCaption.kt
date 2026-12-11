package app.moneta.feature.budget.ui

import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum
import app.moneta.feature.budget.state.EnvelopeGroupUi
import app.moneta.feature.budget.state.EnvelopeUi

/**
 * Caption variants of an envelope row, from the full one to the shortest. The envelope is told by what was in it (8.6):
 * «потрачено X из Z», Z = carryover + allocated + refunds + coverage = available + spent, so Z − X is the amount on the
 * right. Without spending — where the money came from: «перенос 8 000 · распределено 8 000», zeros left out. Before the
 * budget start there is no carryover: Z is the allocated amount. An archived envelope with money is marked «в архиве · ».
 * Amounts have no minor units. The row shows the first variant that fits in one line, a number is never cut.
 */
internal fun envelopeCaptionVariants(envelope: EnvelopeUi): List<String> {
    val currency = envelope.allocated.total.currency
    val spent = -envelope.activity.lines.map { it.amount }.filter { it.amountMinor < 0 }.sum(currency)
    val had = envelope.available?.total?.let { it + spent } ?: envelope.allocated.total
    val prefix = if (envelope.archived) "в архиве · " else ""
    val variants = if (spent.isZero) {
        sourcesCaption(envelope.carryover?.total, envelope.allocated.total)
    } else {
        spentCaption(spent, had)
    }
    return variants.map { prefix + it }
}

/** Caption of a group row, by the same rule over the whole group. */
internal fun groupCaptionVariants(group: EnvelopeGroupUi): List<String> {
    val members = listOfNotNull(group.own) + group.envelopes
    val currency = group.allocated.currency
    val had = group.available?.let { it + group.spent } ?: group.allocated
    return if (group.spent.isZero) {
        val carry = members.mapNotNull { it.carryover?.total }.takeIf { it.isNotEmpty() }?.sum(currency)
        sourcesCaption(carry, group.allocated)
    } else {
        spentCaption(group.spent, had)
    }
}

private fun spentCaption(spent: Money, had: Money): List<String> {
    val head = "потрачено ${whole(spent)}"
    return if (had.amountMinor > 0) listOf("$head из ${whole(had)}", head) else listOf(head)
}

/** «перенос 8 000 · распределено 8 000», then the carryover alone; nothing for an empty envelope. */
private fun sourcesCaption(carry: Money?, allocated: Money): List<String> {
    val parts = listOfNotNull(
        carry?.takeIf { it.amountMinor > 0 }?.let { "перенос ${whole(it)}" },
        allocated.takeIf { !it.isZero }?.let { "распределено ${formatAmount(it, AmountSign.Auto, wholeUnits = true)}" },
    )
    return when (parts.size) {
        0 -> listOf("")
        1 -> parts
        else -> listOf(parts.joinToString(" · "), parts.first())
    }
}

private fun whole(amount: Money): String = formatAmount(amount, AmountSign.None, wholeUnits = true)
