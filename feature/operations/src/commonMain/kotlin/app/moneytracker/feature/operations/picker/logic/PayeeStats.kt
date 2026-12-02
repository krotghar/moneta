package app.moneytracker.feature.operations.picker.logic

import app.moneytracker.core.designsystem.mapping.CategoryVisual
import app.moneytracker.core.designsystem.mapping.categoryVisualOf
import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationKind
import app.moneytracker.core.model.payee.Payee
import app.moneytracker.core.model.payee.PayeeId
import kotlinx.datetime.LocalDate

internal data class PayeeItem(
    val id: PayeeId,
    val name: String,
    /** Category to put on the entry screen together with this payee. */
    val category: Category?,
    val categoryVisual: CategoryVisual?,
    val count: Int,
    val last: LocalDate?,
)

internal data class PayeeListing(val isSearch: Boolean, val items: List<PayeeItem>)

internal object PayeeStats {
    const val RECENT_LIMIT = 30

    /** Every payee with the stats; the most recently used first, never used ones by name at the end. */
    fun build(
        payees: List<Payee>,
        operations: List<Operation>,
        categories: List<Category>,
        kind: OperationKind,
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
                )
            }
            .sortedWith(
                compareByDescending<PayeeItem> { it.last != null }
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
