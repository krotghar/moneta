package app.moneta.feature.budget.state

import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum

internal enum class PartKind { Carry, Allocated, Spent, Refunds, Covered }

/** A line of «из чего» of a card: a signed share of «Доступно». */
internal data class CardPart(val kind: PartKind, val amount: Money)

/**
 * What «Доступно» of [envelope] is made of; the parts add up to it. Before the budget start there is no carryover and
 * no «Доступно». Refunds and the group coverage are listed only when there are any.
 */
internal fun envelopeParts(envelope: EnvelopeUi): List<CardPart> {
    val currency = envelope.allocated.total.currency
    val activity = envelope.activity.lines.map { it.amount }
    val refunds = activity.filter { it.amountMinor > 0 }.sum(currency)
    val covered = envelope.covered?.total
    return listOfNotNull(
        envelope.carryover?.let { CardPart(PartKind.Carry, it.total) },
        CardPart(PartKind.Allocated, envelope.allocated.total),
        CardPart(PartKind.Spent, activity.filter { it.amountMinor < 0 }.sum(currency)),
        refunds.takeIf { !it.isZero }?.let { CardPart(PartKind.Refunds, it) },
        covered?.takeIf { !it.isZero }?.let { CardPart(PartKind.Covered, it) },
    )
}

/** The group's own envelope and its subcategories as the card lists them; with «Доступно» they add up to the group's. */
internal data class GroupMembers(val own: EnvelopeUi?, val children: List<EnvelopeUi>) {
    val all: List<EnvelopeUi> get() = listOfNotNull(own) + children
}

internal fun groupMembers(state: BudgetUiState.Ready, group: EnvelopeGroupUi): GroupMembers = GroupMembers(
    own = group.own,
    children = state.envelopes.filter { it.parentId == group.categoryId && !(it.archived && it.isZero()) }
        .sortedBy { it.name.lowercase() },
)
