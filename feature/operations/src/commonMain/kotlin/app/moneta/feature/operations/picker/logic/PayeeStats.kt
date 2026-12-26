package app.moneta.feature.operations.picker.logic

import app.moneta.core.designsystem.mapping.CategoryVisual
import app.moneta.core.designsystem.mapping.categoryVisualOf
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.categoryId
import app.moneta.core.model.operation.payeeId
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

internal data class PayeeItem(
    val id: PayeeId,
    val name: String,
    /** The payee's usual category; it is never put on the operation (6.8). */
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

    const val RECENT_DAYS = 90

    /**
     * Every payee with the stats: payees ever used with [categoryId] first, then the rest. Inside a group the most
     * frequent over the last [RECENT_DAYS] days first (with [categoryId] in the first group); payees without
     * operations in that window go below, by frequency over all time; then the most recent, then by name.
     */
    fun build(
        payees: List<Payee>,
        operations: List<Operation>,
        categories: List<Category>,
        kind: OperationKind,
        today: LocalDate,
        categoryId: CategoryId? = null,
    ): List<PayeeItem> {
        val recentFrom = today.minus(DatePeriod(days = RECENT_DAYS))
        val categoriesById = categories.associateBy { it.id }
        val wanted = if (kind == OperationKind.INCOME) OperationKind.INCOME else OperationKind.EXPENSE
        val byPayee = operations.groupBy { it.details.payeeId() }
        return payees
            .map { payee ->
                val own = byPayee[payee.id].orEmpty().sortedWith(newestFirst)
                val category = categoryOf(own, wanted, categoriesById)
                val withCategory = if (categoryId == null) emptyList() else own.filter { categoryIdOf(it.details) == categoryId }
                val ranked = withCategory.ifEmpty { own }
                val item = PayeeItem(
                    id = payee.id,
                    name = payee.name,
                    category = category,
                    categoryVisual = category?.let { categoryVisualOf(it, categoriesById) },
                    count = own.size,
                    last = own.firstOrNull()?.date,
                    categoryCount = withCategory.size,
                )
                Ranked(item, recentCount = ranked.count { it.date >= recentFrom }, allTimeCount = ranked.size)
            }
            .sortedWith(
                compareByDescending<Ranked> { it.item.categoryCount > 0 }
                    .thenByDescending { it.recentCount }
                    .thenByDescending { if (it.recentCount == 0) it.allTimeCount else 0 }
                    .thenByDescending { it.item.last }
                    .thenBy { it.item.name.lowercase() },
            )
            .map { it.item }
    }

    /** The category of the last operation of the payee, [PayeeItem.category]; [except] — the operation being sorted out. */
    fun usualCategory(
        payeeId: PayeeId,
        kind: OperationKind,
        operations: List<Operation>,
        categories: List<Category>,
        except: OperationId? = null,
    ): Category? = categoryOf(
        newestFirstOperations = operations.filter { it.id != except && it.details.payeeId() == payeeId }.sortedWith(newestFirst),
        wanted = if (kind == OperationKind.INCOME) OperationKind.INCOME else OperationKind.EXPENSE,
        categoriesById = categories.associateBy { it.id },
    )

    private class Ranked(val item: PayeeItem, val recentCount: Int, val allTimeCount: Int)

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

    private fun categoryIdOf(details: OperationDetails): CategoryId? =
        if (details is OperationDetails.Expense || details is OperationDetails.Income) details.categoryId() else null

    private fun categoryOf(
        newestFirstOperations: List<Operation>,
        wanted: OperationKind,
        categoriesById: Map<CategoryId, Category>,
    ): Category? {
        val allowedKinds = if (wanted == OperationKind.INCOME) setOf(CategoryKind.INCOME, CategoryKind.BOTH) else setOf(CategoryKind.EXPENSE, CategoryKind.BOTH)
        fun usable(op: Operation): Category? {
            val category = categoryIdOf(op.details)?.let(categoriesById::get) ?: return null
            return category.takeIf { !it.archived && !it.isSystem && it.kind in allowedKinds }
        }
        val sameKind = newestFirstOperations.firstNotNullOfOrNull { if (it.details.kind == wanted) usable(it) else null }
        return sameKind ?: newestFirstOperations.firstNotNullOfOrNull(::usable)
    }
}
