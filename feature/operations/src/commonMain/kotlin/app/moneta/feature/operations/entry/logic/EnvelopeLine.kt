package app.moneta.feature.operations.entry.logic

import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.DraftBudget
import app.moneta.core.budget.leftByCategory
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.account.Account
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.Money
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth

/** The last row of the amount field: the envelope of the category (or free money) as it will be after saving. */
internal data class EnvelopeLineUi(val label: String, val amount: String, val negative: Boolean)

/** Where the money of the draft goes in the budget (8.1). */
internal sealed interface BudgetTarget {
    data object Free : BudgetTarget

    data class Envelope(val categoryId: CategoryId) : BudgetTarget
}

/** The amount field that shows the row: the first one, the receiving one of a transfer, the account one of a purchase. */
internal enum class EnvelopeSlot { From, To, Account }

/** The row without its amount: what the mapper knows before the budget is counted. [subcategories] — of the target that is a group. */
internal data class EnvelopeSpec(
    val target: BudgetTarget,
    val label: String,
    val month: YearMonth,
    val slot: EnvelopeSlot,
    val subcategories: List<Category> = emptyList(),
)

/** The budget the row reads: still being counted, or counted (`null` — no budget to show). */
internal sealed interface BudgetState {
    data object Pending : BudgetState

    data class Counted(val budget: DraftBudget?) : BudgetState
}

internal object EnvelopeLine {

    /**
     * What the draft changes in the budget: a budget expense without a category and money coming into the budget —
     * free money; an expense with a category or a refund (an income with an expense category) — that envelope.
     * `null` when the budget does not move: an off-budget account, a transfer within the budget or outside it.
     */
    fun targetOf(kind: EntryKind, from: Account?, to: Account?, categoryId: CategoryId?, categories: List<Category>): BudgetTarget? {
        if (from == null) return null
        val envelope = categoryId?.let { BudgetTarget.Envelope(it) }
        return when (kind) {
            EntryKind.Expense -> if (from.inBudget) envelope ?: BudgetTarget.Free else null
            EntryKind.Income -> when {
                !from.inBudget -> null
                categories.firstOrNull { it.id == categoryId }?.kind == CategoryKind.EXPENSE -> envelope
                else -> BudgetTarget.Free
            }
            EntryKind.Transfer -> when {
                to == null -> null
                from.inBudget && !to.inBudget -> envelope ?: BudgetTarget.Free
                !from.inBudget && to.inBudget -> BudgetTarget.Free
                else -> null
            }
        }
    }

    /** The row of [target] in the month of [date]; another month than today's is named: «конверт «Продукты» в ноябре». */
    fun spec(target: BudgetTarget?, date: LocalDate, categories: List<Category>, today: LocalDate, slot: EnvelopeSlot): EnvelopeSpec? {
        if (target == null) return null
        val month = date.yearMonth
        val monthText = if (month == today.yearMonth) "" else " ${RuDates.inMonth(month, today.year)}"
        val name = when (target) {
            BudgetTarget.Free -> "свободно"
            is BudgetTarget.Envelope -> "конверт «${categories.firstOrNull { it.id == target.categoryId }?.name ?: return null}»"
        }
        val subcategories = categories.filter { target is BudgetTarget.Envelope && it.parentId == target.categoryId }
        return EnvelopeSpec(target, name + monthText, month, slot, subcategories)
    }

    /** What is left in every envelope after saving, by the id of its category; empty while the budget is counted. */
    fun left(state: BudgetState): Map<String, Money> =
        (state as? BudgetState.Counted)?.budget?.left()?.mapKeys { it.key.value.toString() }.orEmpty()

    private fun DraftBudget.left(): Map<CategoryId, Money> =
        (after as? BudgetMonth.Active)?.envelopes?.associate { it.categoryId to it.available.total }.orEmpty()

    /**
     * The row of [spec] by [state]: while the budget is counted (or is still of another month) the label without an
     * amount keeps the height of the field; no budget or a month before its start — no row. A group shows all its money,
     * as the list of the categories and the budget do.
     */
    fun fill(spec: EnvelopeSpec?, state: BudgetState): EnvelopeLineUi? {
        if (spec == null) return null
        val pending = EnvelopeLineUi(spec.label, "", negative = false)
        val budget = when (state) {
            BudgetState.Pending -> return pending
            is BudgetState.Counted -> state.budget ?: return null
        }
        if (budget.after.month != spec.month) return pending
        val noRate = if (budget.draftWithoutRate) " · нет курса" else ""
        return when (val target = spec.target) {
            BudgetTarget.Free -> line(spec.label, budget.free() ?: return null, noRate)
            is BudgetTarget.Envelope -> {
                val envelope = budget.envelope(target.categoryId) ?: return null
                val available = leftByCategory(budget.left(), spec.subcategories).getValue(target.categoryId)
                val state = when {
                    available.amountMinor < 0 -> " · перерасход"
                    envelope.covered.total.amountMinor > 0 -> " · докроет родитель"
                    else -> ""
                }
                line(spec.label + state, available, noRate)
            }
        }
    }

    private fun line(label: String, amount: Money, noRate: String) =
        EnvelopeLineUi(label + noRate, formatAmount(amount, AmountSign.Auto), amount.amountMinor < 0)
}
