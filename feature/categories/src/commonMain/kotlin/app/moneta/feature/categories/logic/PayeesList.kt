package app.moneta.feature.categories.logic

import app.moneta.core.designsystem.format.ruPlural
import app.moneta.core.designsystem.mapping.CategoryVisual
import app.moneta.core.designsystem.mapping.categoryVisualOf
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.RecurringOperation
import kotlinx.datetime.LocalDate

/**
 * A row of «Получатели»: [subtitle] is `212 операций · Продукты`, with `· 1 регулярный платёж` when rules name it;
 * [visual] is the frequent category's, `null` without one.
 */
data class PayeeRowUi(
    val id: PayeeId,
    val name: String,
    val subtitle: String,
    val operationCount: Int,
    val ruleCount: Int,
    val visual: CategoryVisual?,
    /** The latest operation that is not planned. */
    val lastDate: LocalDate? = null,
    /** Expenses of the last half year in the main currency; `null` when there are none with a known rate. */
    val spent: Money? = null,
    /** Name of the frequent category. */
    val category: String? = null,
) {
    /** Deletion keeps no dangling reference: nothing, not even a recurring rule, points at the payee. */
    val deletable: Boolean get() = operationCount == 0 && ruleCount == 0
}

internal object PayeesList {
    const val NO_OPERATIONS = "нет операций"

    /** Payees by the number of their operations (debts included), then by name. */
    fun build(
        payees: List<Payee>,
        operations: List<Operation>,
        rules: List<RecurringOperation>,
        categories: List<Category>,
        spending: PayeeSpending? = null,
    ): List<PayeeRowUi> {
        val byPayee = operations.groupBy { payeeOf(it.details) }
        val byCategory = categories.associateBy { it.id }
        val used = operations.mapNotNull { operation -> payeeOf(operation.details)?.let { it to categoryOf(operation.details) } }
            .groupBy({ it.first }, { it.second })
        val ruleCounts = rules.mapNotNull { payeeOf(it.details) }.groupingBy { it }.eachCount()
        return payees
            .map { payee ->
                val categoryIds = used[payee.id].orEmpty()
                val frequent = categoryIds.filterNotNull().groupingBy { it }.eachCount().maxByOrNull { it.value }?.key?.let(byCategory::get)
                val count = categoryIds.size
                val ruleCount = ruleCounts[payee.id] ?: 0
                PayeeRowUi(
                    id = payee.id,
                    name = payee.name,
                    subtitle = subtitle(count, frequent?.name, ruleCount),
                    operationCount = count,
                    ruleCount = ruleCount,
                    visual = frequent?.let { categoryVisualOf(it, byCategory) },
                    lastDate = byPayee[payee.id].orEmpty()
                        .filter { spending == null || it.date <= spending.today }
                        .maxOfOrNull { it.date },
                    spent = spending?.of(byPayee[payee.id].orEmpty()),
                    category = frequent?.name,
                )
            }
            .sortedWith(compareByDescending<PayeeRowUi> { it.operationCount }.thenBy { it.name.lowercase() })
    }

    /** Rows whose name contains [query] in any case; a blank one keeps all. */
    fun filter(rows: List<PayeeRowUi>, query: String): List<PayeeRowUi> {
        val wanted = query.trim().lowercase()
        return if (wanted.isEmpty()) rows else rows.filter { wanted in it.name.lowercase() }
    }

    fun rulesText(count: Int): String = "$count ${ruPlural(count, "регулярный платёж", "регулярных платежа", "регулярных платежей")}"

    private fun subtitle(count: Int, category: String?, ruleCount: Int): String = buildList {
        when {
            count > 0 -> add(CategoriesTree.operationsText(count))
            ruleCount == 0 -> add(NO_OPERATIONS)
        }
        if (count > 0 && category != null) add(category)
        if (ruleCount > 0) add(rulesText(ruleCount))
    }.joinToString(" · ")

    private fun payeeOf(details: OperationDetails): PayeeId? = when (details) {
        is OperationDetails.Expense -> details.payeeId
        is OperationDetails.Income -> details.payeeId
        is OperationDetails.Debt -> details.counterpartyId
        is OperationDetails.Transfer -> null
    }

    private fun categoryOf(details: OperationDetails): CategoryId? = when (details) {
        is OperationDetails.Expense -> details.categoryId
        is OperationDetails.Income -> details.categoryId
        is OperationDetails.Debt -> details.categoryId
        is OperationDetails.Transfer -> null
    }
}
