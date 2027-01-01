package app.moneta.feature.budget.state

import app.moneta.core.designsystem.content.EnvelopeNote
import app.moneta.core.designsystem.content.EnvelopeNoteKind
import app.moneta.core.designsystem.mapping.CategoryVisual
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum
import app.moneta.feature.budget.ui.envelopeNote
import app.moneta.feature.budget.ui.groupNote
import kotlinx.datetime.YearMonth

internal sealed interface BudgetRowKey {
    data object Total : BudgetRowKey

    data class Group(val id: CategoryId) : BudgetRowKey

    data class Envelope(val id: CategoryId) : BudgetRowKey

    data object Uncategorized : BudgetRowKey
}

/** What stands before «Доступно»; [Over] is said for a group only, an envelope has its red capsule. */
internal enum class RowMark { Covered, Planned, Short, Over }

/** One row of the month table. [carryover] and [available] are null before the budget start. */
internal data class BudgetRow(
    val key: BudgetRowKey,
    val month: YearMonth,
    val name: String,
    val visual: CategoryVisual?,
    val child: Boolean,
    val carryover: Money?,
    val allocated: Money,
    /** [expense] less [refunds]. */
    val spent: Money,
    val expense: Money,
    val refunds: Money,
    val available: Money?,
    val usual: Money?,
    val past: List<PastFigures?>,
    val note: String?,
    val mark: RowMark?,
    val archived: Boolean,
    val editable: Boolean,
    /** Only a group with subcategories folds. */
    val collapsed: Boolean?,
)

/**
 * The rows of the month: the total, then every group with its subcategories; its own money is in its sums and in its card
 * only. [collapsed] holds the ids of folded groups.
 */
internal fun budgetRows(
    state: BudgetUiState.Ready,
    collapsed: Set<String>,
    currentMonth: YearMonth,
    /** The past months are on the screen: a row with figures there is listed too, without edits if only for them. */
    showsPast: Boolean = false,
): List<BudgetRow> {
    val currency = state.mainCurrency
    val byId = state.envelopes.associateBy { it.categoryId }

    fun usual(spentOf: (PastMonth) -> Money?) = usualSpent(state.past, currentMonth, currency, spentOf)

    fun hadFigures(envelope: EnvelopeUi) = showsPast && state.past.any { it.envelopes[envelope.categoryId]?.isZero == false }

    fun envelopeRow(
        envelope: EnvelopeUi,
        key: BudgetRowKey,
        name: String,
        visual: CategoryVisual?,
        child: Boolean,
        /** `false` — listed for the past months only. */
        ofThisMonth: Boolean = true,
    ): BudgetRow {
        val id = envelope.categoryId
        return BudgetRow(
            key = key,
            month = state.month,
            name = name,
            visual = visual,
            child = child,
            carryover = envelope.carryover?.total,
            allocated = envelope.allocated.total,
            spent = -envelope.activity.total,
            expense = expenseOf(listOf(envelope), currency),
            refunds = refundsOf(listOf(envelope), currency),
            available = envelope.available?.total,
            usual = usual { it.envelopes[id]?.spent },
            past = state.past.map { it.envelopes[id] },
            note = envelopeNote(envelope)?.text,
            mark = markOf(envelope),
            archived = envelope.archived,
            // As on the phone, no new money goes into an archived category that holds none.
            editable = ofThisMonth && state.canEdit && key is BudgetRowKey.Envelope && !envelope.isHiddenArchived(),
            collapsed = null,
        )
    }

    fun sumRow(
        members: List<EnvelopeUi>,
        key: BudgetRowKey,
        name: String,
        visual: CategoryVisual?,
        usual: Money?,
        past: List<PastFigures?>,
    ) = BudgetRow(
        key = key,
        month = state.month,
        name = name,
        visual = visual,
        child = false,
        carryover = if (state.isBeforeStart) null else members.mapNotNull { it.carryover?.total }.sum(currency),
        allocated = members.map { it.allocated.total }.sum(currency),
        spent = monthSpent(members, currency),
        expense = expenseOf(members, currency),
        refunds = refundsOf(members, currency),
        available = if (state.isBeforeStart) null else members.mapNotNull { it.available?.total }.sum(currency),
        usual = usual,
        past = past,
        note = null,
        mark = null,
        archived = false,
        editable = false,
        collapsed = null,
    )

    val rows = mutableListOf(
        sumRow(state.envelopes, BudgetRowKey.Total, "Всего", null, usual { it.total.spent }, state.past.map { it.total }),
    )
    // A group made for the past alone holds envelopes this month does not have.
    val ofMonth = state.envelopes.map { it.categoryId }.toSet()
    fun EnvelopeUi.isOfMonth() = categoryId in ofMonth && !isHiddenRow()
    val groups = if (showsPast && state.pastGroups.isNotEmpty()) state.pastGroups else state.groups
    for (group in groups) {
        val members = listOfNotNull(group.own) + group.envelopes
        if (members.none { it.isOfMonth() || hadFigures(it) }) continue
        if (!group.hasSubcategories) {
            val envelope = group.envelopes.single()
            rows += envelopeRow(
                envelope, BudgetRowKey.Envelope(envelope.categoryId), envelope.name, envelope.visual, child = false,
                ofThisMonth = envelope.isOfMonth(),
            )
            continue
        }
        val id = group.categoryId
        val folded = id.value.toString() in collapsed
        rows += sumRow(
            members, BudgetRowKey.Group(id), group.name, group.visual,
            usual { it.groups[id]?.spent }, state.past.map { it.groups[id] },
        ).copy(archived = group.own?.archived == true, collapsed = folded).noted(groupNote(group, collapsed = true))
        if (folded) continue
        group.envelopes.filter { it.isOfMonth() || hadFigures(it) }.forEach {
            rows += envelopeRow(it, BudgetRowKey.Envelope(it.categoryId), it.name, it.visual, child = true, ofThisMonth = it.isOfMonth())
        }
    }
    val uncategorized = byId[CategoryId.UNCATEGORIZED]
    if (uncategorized != null && !uncategorized.isListed && (uncategorized.activity.lines.isNotEmpty() || hadFigures(uncategorized))) {
        rows += envelopeRow(uncategorized, BudgetRowKey.Uncategorized, uncategorized.name, uncategorized.visual, child = false)
    }
    return rows
}

/** The note of a group as its folded row on a phone tells it: the sign in the row and the words in its hint. */
private fun BudgetRow.noted(note: EnvelopeNote?): BudgetRow = copy(
    note = note?.text,
    mark = when (note?.kind) {
        EnvelopeNoteKind.Overspent -> RowMark.Over
        EnvelopeNoteKind.Covered -> RowMark.Covered
        EnvelopeNoteKind.Warning -> RowMark.Short
        EnvelopeNoteKind.Planned -> RowMark.Planned
        null -> null
    },
)

private fun EnvelopeUi.isHiddenRow(): Boolean = archived && isZero()

private fun expenseOf(envelopes: List<EnvelopeUi>, currency: CurrencyCode): Money =
    -envelopes.flatMap { it.activity.lines }.map { it.amount }.filter { it.amountMinor < 0 }.sum(currency)

private fun refundsOf(envelopes: List<EnvelopeUi>, currency: CurrencyCode): Money =
    envelopes.flatMap { it.activity.lines }.map { it.amount }.filter { it.amountMinor > 0 }.sum(currency)

private fun markOf(envelope: EnvelopeUi): RowMark? = when {
    // Below zero the red capsule says it already.
    envelope.expectedExceedsAvailable && (envelope.available?.total?.amountMinor ?: 0L) >= 0L -> RowMark.Short
    envelope.role == EnvelopeRole.Child && (envelope.covered?.total?.amountMinor ?: 0L) > 0L -> RowMark.Covered
    (envelope.expected?.total?.amountMinor ?: 0L) > 0L -> RowMark.Planned
    else -> null
}
