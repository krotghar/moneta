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
 * Category of an expense or income guessed from the history of the account by the typed amount: operations of the
 * same kind with an amount within [TOLERANCE_PERCENT] vote for their category, fresher ones weigh more.
 */
internal object CategorySuggestion {
    const val TOLERANCE_PERCENT = 10
    const val HALF_LIFE_DAYS = 90.0
    const val MIN_SCORE = 0.5
    const val MIN_SHARE = 0.6

    /** The category the history of [account] suggests for [amountMinor] typed in [currency]; `null` — no confident one. */
    fun suggest(
        amountMinor: Long,
        currency: CurrencyCode,
        account: Account,
        mode: CategoryMode,
        operations: List<Operation>,
        categories: List<Category>,
        today: LocalDate,
    ): CategoryId? {
        if ((mode != CategoryMode.Expense && mode != CategoryMode.Income) || amountMinor <= 0) return null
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
        val best = scores.maxByOrNull { it.value } ?: return null
        return best.key.takeIf { best.value >= MIN_SCORE && best.value / scores.values.sum() >= MIN_SHARE }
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
