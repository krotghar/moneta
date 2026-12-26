package app.moneta.feature.budget.state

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

internal enum class RowMark { Covered, Planned, Short }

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
 * The rows of the month: the total, then every group with its own money and subcategories. [collapsed] holds the ids of
 * folded groups; [current] — the current row of the table: the own money of its group is shown even when empty.
 */
internal fun budgetRows(
    state: BudgetUiState.Ready,
    collapsed: Set<String>,
    currentMonth: YearMonth,
    current: BudgetRowKey?,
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
        spent = -members.map { it.activity.total }.sum(currency),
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
        ).copy(note = groupNote(group, folded)?.text, archived = group.own?.archived == true, collapsed = folded)
        if (folded) continue
        val own = group.own
        // An archived parent takes no new money: its own row is there only as any archived one, with something in the month.
        // Any row of the group keeps it: the rows under the pointer move less.
        val asked = current == BudgetRowKey.Group(id) || current == BudgetRowKey.Envelope(id) ||
            group.envelopes.any { current == BudgetRowKey.Envelope(it.categoryId) }
        if (own != null) {
            val listed = own.isOfMonth() && (own.archived || asked || own.hasMonthFigures())
            if (listed || hadFigures(own)) {
                rows += envelopeRow(own, BudgetRowKey.Envelope(id), "Свои деньги", null, child = true, ofThisMonth = listed)
            }
        }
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

private fun EnvelopeUi.isHiddenRow(): Boolean = archived && isZero()

/** Any non-zero figure of the month, or money expected to go out of the envelope. */
private fun EnvelopeUi.hasMonthFigures(): Boolean =
    listOf(carryover, allocated, available, covered, expected).any { it != null && !it.total.isZero } ||
        activity.lines.any { !it.amount.isZero }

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
