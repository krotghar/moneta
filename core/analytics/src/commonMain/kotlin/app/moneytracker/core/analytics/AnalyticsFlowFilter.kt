package app.moneytracker.core.analytics

import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.payee.PayeeId
import app.moneytracker.core.model.tag.TagId
import kotlinx.datetime.LocalDate

/**
 * Which flows a report line stands for; `type = null` means EXPENSE and REFUND, `type = INCOME` leaves out money brought
 * back from savings. Transfers between two budget accounts are not flows: take them from `OperationRepository`.
 */
data class AnalyticsFlowFilter(
    val period: AnalyticsPeriod,
    val type: FlowType? = null,
    val categoryId: CategoryId? = null,
    val includeSubcategories: Boolean = true,
    val tagId: TagId? = null,
    val accountId: AccountId? = null,
    val payeeId: PayeeId? = null,
    val date: LocalDate? = null,
)

/** [total] is signed: EXPENSE and INCOME add, REFUND subtracts. */
data class FlowSelection(val flows: List<AnalyticsFlow>, val total: Money, val count: Int)

/** Flows matching [filter], newest first. */
fun AnalyticsBook.flows(filter: AnalyticsFlowFilter): FlowSelection {
    val selected = flows.filter { flow ->
        flow.date >= filter.period.from && flow.date <= filter.period.to &&
            (filter.date == null || flow.date == filter.date) &&
            (if (filter.type == null) flow.type != FlowType.INCOME else flow.type == filter.type) &&
            !(filter.type == FlowType.INCOME && flow.isSavingsTransfer) &&
            (filter.categoryId == null || categoryMatches(flow, filter.categoryId, filter.includeSubcategories)) &&
            (filter.tagId == null || filter.tagId in flow.tagIds) &&
            (filter.accountId == null || flow.accountId == filter.accountId) &&
            (filter.payeeId == null || flow.payeeId == filter.payeeId)
    }.asReversed()
    val total = selected.sumOf { if (it.type == FlowType.REFUND) -it.amount.amountMinor else it.amount.amountMinor }
    return FlowSelection(selected, Money(total, mainCurrency), selected.size)
}

private fun AnalyticsBook.categoryMatches(flow: AnalyticsFlow, id: CategoryId, includeSubcategories: Boolean): Boolean =
    if (includeSubcategories) isWithin(flow.categoryId, id) else flow.categoryId == id
