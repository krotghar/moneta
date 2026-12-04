package app.moneta.feature.operations.picker.logic

import app.moneta.core.designsystem.mapping.CategoryVisual
import app.moneta.core.designsystem.mapping.categoryVisualOf
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import kotlinx.datetime.LocalDate

internal data class PayeeItem(
    val id: PayeeId,
    val name: String,
    /** Category to put on the entry screen together with this payee. */
    val category: Category?,
    val categoryVisual: CategoryVisual?,
    val count: Int,
    val last: LocalDate?,
    /** Operations of the payee with the category chosen on the form; `0` when no category is chosen. */
    val categoryCount: Int = 0,
)

internal data class PayeeListing(val isSearch: Boolean, val items: List<PayeeItem>)

internal object PayeeStats {
    const val RECENT_LIMIT = 30

    /**
     * Every payee with the stats: payees used with [categoryId] first (more often with it first), then the rest;
     * inside a group the most frequent first, then the most recent, then by name — never used ones end up last.
     */
    fun build(
        payees: List<Payee>,
        operations: List<Operation>,
        categories: List<Category>,
        kind: OperationKind,
        categoryId: CategoryId? = null,
    ): List<PayeeItem> {
        val categoriesById = categories.associateBy { it.id }
        val wanted = if (kind == OperationKind.INCOME) OperationKind.INCOME else OperationKind.EXPENSE
        val allowedKinds = if (wanted == OperationKind.INCOME) setOf(CategoryKind.INCOME, CategoryKind.BOTH) else setOf(CategoryKind.EXPENSE, CategoryKind.BOTH)
        val byPayee = operations.groupBy { payeeOf(it.details) }
        return payees
            .map { payee ->
                val own = byPayee[payee.id].orEmpty().sortedWith(newestFirst)
                val category = categoryOf(own, wanted, allowedKinds, categoriesById)
                PayeeItem(
                    id = payee.id,
                    name = payee.name,
                    category = category,
                    categoryVisual = category?.let { categoryVisualOf(it, categoriesById) },
                    count = own.size,
                    last = own.firstOrNull()?.date,
                    categoryCount = if (categoryId == null) 0 else own.count { categoryIdOf(it.details) == categoryId },
                )
            }
            .sortedWith(
                compareByDescending<PayeeItem> { it.categoryCount }
                    .thenByDescending { it.count }
                    .thenByDescending { it.last }
                    .thenBy { it.name.lowercase() },
            )
    }

    /** Without a query — «Недавние» (up to [RECENT_LIMIT]); with one — everything that contains it. */
    fun visible(items: List<PayeeItem>, query: String): PayeeListing {
        val needle = query.trim()
        return if (needle.isEmpty()) {
            PayeeListing(isSearch = false, items = items.take(RECENT_LIMIT))
        } else {
            PayeeListing(isSearch = true, items = items.filter { it.name.contains(needle, ignoreCase = true) })
        }
    }


    private val newestFirst = compareByDescending<Operation> { it.date }.thenByDescending { it.meta.createdAt }

    private fun payeeOf(details: OperationDetails): PayeeId? = when (details) {
        is OperationDetails.Expense -> details.payeeId
        is OperationDetails.Income -> details.payeeId
        is OperationDetails.Debt -> details.counterpartyId
        is OperationDetails.Transfer -> null
    }

    private fun categoryIdOf(details: OperationDetails): CategoryId? = when (details) {
        is OperationDetails.Expense -> details.categoryId
        is OperationDetails.Income -> details.categoryId
        else -> null
    }

    private fun categoryOf(
        newestFirstOperations: List<Operation>,
        wanted: OperationKind,
        allowedKinds: Set<CategoryKind>,
        categoriesById: Map<CategoryId, Category>,
    ): Category? {
        fun usable(op: Operation): Category? {
            val category = categoryIdOf(op.details)?.let(categoriesById::get) ?: return null
            return category.takeIf { !it.archived && !it.isSystem && it.kind in allowedKinds }
        }
        val sameKind = newestFirstOperations.firstNotNullOfOrNull { if (it.details.kind == wanted) usable(it) else null }
        return sameKind ?: newestFirstOperations.firstNotNullOfOrNull(::usable)
    }
}
