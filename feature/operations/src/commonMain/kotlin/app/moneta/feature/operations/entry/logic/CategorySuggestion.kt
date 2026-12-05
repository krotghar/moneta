package app.moneta.feature.operations.entry.logic

import app.moneta.core.model.account.Account
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.categoryId
import app.moneta.core.model.operation.OperationDetails
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow

/**
 * Categories of an expense or income that are likely for the typed amount by the history of the account: operations of
 * the same kind with an amount within [TOLERANCE_PERCENT] vote for their category, fresher ones weigh more.
 */
internal object CategorySuggestion {
    const val TOLERANCE_PERCENT = 10
    const val HALF_LIFE_DAYS = 90.0
    const val MIN_SCORE = 0.5
    const val MIN_SHARE = 0.1

    /** Categories the history of [account] makes likely for [amountMinor] typed in [currency], the heaviest first. */
    fun likely(
        amountMinor: Long,
        currency: CurrencyCode,
        account: Account,
        mode: CategoryMode,
        operations: List<Operation>,
        categories: List<Category>,
        today: LocalDate,
    ): List<CategoryId> {
        if ((mode != CategoryMode.Expense && mode != CategoryMode.Income) || amountMinor <= 0) return emptyList()
        val categoriesById = categories.associateBy { it.id }
        val scores = mutableMapOf<CategoryId, Double>()
        for (operation in operations) {
            val details = operation.details
            val candidate = comparableAmount(details, mode, account, currency) ?: continue
            if (abs(candidate - amountMinor) * 100 > amountMinor * TOLERANCE_PERCENT) continue
            val categoryId = categoryIdOf(details) ?: continue
            val category = categoriesById[categoryId] ?: continue
            if (category.archived || category.isSystem || !CategoryRule.allows(mode, category)) continue
            val ageDays = max(0, operation.date.daysUntil(today))
            scores[categoryId] = (scores[categoryId] ?: 0.0) + 0.5.pow(ageDays / HALF_LIFE_DAYS)
        }
        val total = scores.values.sum()
        return scores.entries
            .filter { it.value >= MIN_SCORE && it.value / total >= MIN_SHARE }
            .sortedWith(compareByDescending<Map.Entry<CategoryId, Double>> { it.value }.thenBy { categoriesById.getValue(it.key).name.lowercase() })
            .map { it.key }
    }

    private fun comparableAmount(details: OperationDetails, mode: CategoryMode, account: Account, currency: CurrencyCode): Long? {
        val (accountId, amountMinor, original) = when {
            mode == CategoryMode.Expense && details is OperationDetails.Expense ->
                Triple(details.accountId, details.amountMinor, details.original)
            mode == CategoryMode.Income && details is OperationDetails.Income ->
                Triple(details.accountId, details.amountMinor, details.original)
            else -> return null
        }
        if (accountId != account.id) return null
        if (currency == account.currency) return amountMinor
        return original?.takeIf { it.currency == currency }?.amountMinor
    }

    private fun categoryIdOf(details: OperationDetails): CategoryId? =
        if (details is OperationDetails.Expense || details is OperationDetails.Income) details.categoryId() else null
}
