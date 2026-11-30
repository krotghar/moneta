package app.moneytracker.feature.budget.state

import app.moneytracker.core.budget.BudgetMonth
import app.moneytracker.core.budget.BudgetSnapshot
import app.moneytracker.core.budget.Envelope
import app.moneytracker.core.budget.Figure
import app.moneytracker.core.budget.ReferenceEnvelope
import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.category.CategoryId

internal object BudgetUiMapper {

    fun budget(snapshot: BudgetSnapshot, categories: List<Category>, accounts: List<Account>): BudgetUiState =
        when (snapshot) {
            is BudgetSnapshot.NotConfigured ->
                BudgetUiState.NotConfigured(snapshot.missingMainCurrency, snapshot.missingStartMonth)
            is BudgetSnapshot.Ready -> {
                val month = snapshot.month
                val byId = categories.associateBy { it.id }
                val envelopes = envelopesOf(month, byId)
                BudgetUiState.Ready(
                    month = month.month,
                    startMonth = month.startMonth,
                    mainCurrency = month.mainCurrency,
                    isBeforeStart = month is BudgetMonth.BeforeStart,
                    free = (month as? BudgetMonth.Active)?.free,
                    groups = group(envelopes, byId),
                    warnings = month.warnings,
                    names = names(categories, accounts),
                )
            }
        }

    fun envelope(
        snapshot: BudgetSnapshot,
        categoryId: CategoryId,
        categories: List<Category>,
        accounts: List<Account>,
    ): EnvelopeUiState = when (snapshot) {
        is BudgetSnapshot.NotConfigured ->
            EnvelopeUiState.NotConfigured(snapshot.missingMainCurrency, snapshot.missingStartMonth)
        is BudgetSnapshot.Ready -> {
            val month = snapshot.month
            val byId = categories.associateBy { it.id }
            val category = byId[categoryId]
            if (category == null) {
                EnvelopeUiState.CategoryNotFound
            } else {
                val envelope = envelopesOf(month, byId).firstOrNull { it.categoryId == categoryId }
                    ?: emptyEnvelope(category, month)
                EnvelopeUiState.Ready(
                    month = month.month,
                    mainCurrency = month.mainCurrency,
                    isBeforeStart = month is BudgetMonth.BeforeStart,
                    envelope = envelope,
                    warnings = month.warnings,
                    names = names(categories, accounts),
                )
            }
        }
    }

    private fun envelopesOf(month: BudgetMonth, categories: Map<CategoryId, Category>): List<EnvelopeUi> =
        when (month) {
            is BudgetMonth.Active -> month.envelopes.map { active(it, categories[it.categoryId]) }
            is BudgetMonth.BeforeStart -> month.envelopes.map { reference(it, categories[it.categoryId]) }
        }

    private fun active(envelope: Envelope, category: Category?) = EnvelopeUi(
        categoryId = envelope.categoryId,
        name = category?.name.orEmpty(),
        parentId = category?.parentId,
        archived = category?.archived == true,
        isUncategorized = envelope.categoryId == CategoryId.UNCATEGORIZED,
        carryover = envelope.carryover,
        allocated = envelope.allocated,
        activity = envelope.activity,
        available = envelope.available,
        expected = envelope.expected,
        isOverspent = envelope.isOverspent,
        expectedExceedsAvailable = envelope.expectedExceedsAvailable,
    )

    private fun reference(envelope: ReferenceEnvelope, category: Category?) = EnvelopeUi(
        categoryId = envelope.categoryId,
        name = category?.name.orEmpty(),
        parentId = category?.parentId,
        archived = category?.archived == true,
        isUncategorized = envelope.categoryId == CategoryId.UNCATEGORIZED,
        carryover = null,
        allocated = envelope.allocated,
        activity = envelope.activity,
        available = null,
        expected = null,
        isOverspent = false,
        expectedExceedsAvailable = false,
    )

    private fun emptyEnvelope(category: Category, month: BudgetMonth): EnvelopeUi {
        val zero = Figure.of(month.mainCurrency, emptyList())
        val active = month is BudgetMonth.Active
        return EnvelopeUi(
            categoryId = category.id,
            name = category.name,
            parentId = category.parentId,
            archived = category.archived,
            isUncategorized = category.id == CategoryId.UNCATEGORIZED,
            carryover = zero.takeIf { active },
            allocated = zero,
            activity = zero,
            available = zero.takeIf { active },
            expected = zero.takeIf { active },
            isOverspent = false,
            expectedExceedsAvailable = false,
        )
    }

    /** Groups by top-level category, ordered by name; "uncategorized" goes last. */
    private fun group(envelopes: List<EnvelopeUi>, categories: Map<CategoryId, Category>): List<EnvelopeGroupUi> {
        val groups = envelopes.groupBy { it.parentId ?: it.categoryId }.map { (topId, members) ->
            val sorted = members.sortedWith(compareBy<EnvelopeUi> { it.categoryId != topId }.thenBy { it.name.lowercase() })
            EnvelopeGroupUi(topId, categories[topId]?.name.orEmpty(), sorted)
        }
        return groups.sortedWith(
            compareBy<EnvelopeGroupUi> { it.categoryId == CategoryId.UNCATEGORIZED }.thenBy { it.name.lowercase() },
        )
    }

    private fun names(categories: List<Category>, accounts: List<Account>) = BudgetNames(
        categories = categories.associate { it.id to it.name },
        accounts = accounts.associate { it.id to it.name },
    )
}
