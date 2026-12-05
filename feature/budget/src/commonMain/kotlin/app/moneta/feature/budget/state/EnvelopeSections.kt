package app.moneta.feature.budget.state

import app.moneta.core.budget.Figure

/** A group of the budget list with only those of its envelopes that belong to one section. */
data class EnvelopeSection(val group: EnvelopeGroupUi, val envelopes: List<EnvelopeUi>)

/**
 * The budget list split into the main part and the collapsed «Без движения». Hidden archived envelopes are in neither:
 * every other envelope of the source groups lies in exactly one section, except the parent's own money
 * ([EnvelopeGroupUi.own]): it is no row, it only keeps the group in the main part while it is live.
 */
data class EnvelopeSections(
    val main: List<EnvelopeSection>,
    val quiet: List<EnvelopeSection>,
) {
    /** A quiet group without rows counts as one: its parent row. */
    val quietCount: Int get() = quiet.sumOf { maxOf(1, it.envelopes.size) }
}

/** No movement in the month: not a single line in any figure, so there is nothing to show or to act on. */
internal fun EnvelopeUi.isZero(): Boolean =
    listOf(carryover, allocated, activity, available, expected).all { it.isBlank() }

private fun Figure?.isBlank(): Boolean = this == null || (lines.isEmpty() && total.amountMinor == 0L)

/** Something is left in the envelope or is expected to come out of it; before the budget start both are unknown. */
internal fun EnvelopeUi.hasMoney(): Boolean =
    (available?.total?.amountMinor ?: 0L) != 0L || (expected?.total?.amountMinor ?: 0L) != 0L

/** An archived category with no money is not shown in the budget, whatever moved in the month. */
internal fun EnvelopeUi.isHiddenArchived(): Boolean = archived && !hasMoney()

/** Splits [groups] by envelopes, keeping the order of groups and of envelopes inside a group. */
internal fun envelopeSections(groups: List<EnvelopeGroupUi>): EnvelopeSections {
    val main = mutableListOf<EnvelopeSection>()
    val quiet = mutableListOf<EnvelopeSection>()
    groups.forEach { group ->
        val (quietPart, mainPart) = group.envelopes.filterNot { it.isHiddenArchived() }.partition { it.isZero() }
        val ownLive = group.own?.let { !it.isZero() && !it.isHiddenArchived() } == true
        if (mainPart.isNotEmpty() || ownLive) main += EnvelopeSection(group, mainPart)
        val parentOnly = mainPart.isEmpty() && quietPart.isEmpty() && group.own?.isHiddenArchived() == false && !ownLive
        if (quietPart.isNotEmpty() || parentOnly) quiet += EnvelopeSection(group, quietPart)
    }
    return EnvelopeSections(main, quiet)
}
