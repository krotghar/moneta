package app.moneytracker.feature.budget.state

import app.moneytracker.core.budget.BudgetMonth
import app.moneytracker.core.budget.BudgetSnapshot
import app.moneytracker.core.budget.Envelope
import app.moneytracker.core.budget.Figure
import app.moneytracker.core.budget.ReferenceEnvelope
import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.payee.Payee
import app.moneytracker.core.model.payee.PayeeId

internal object BudgetUiMapper {

    fun budget(
        snapshot: BudgetSnapshot,
        categories: List<Category>,
        accounts: List<Account>,
        operations: List<Operation> = emptyList(),
        payees: List<Payee> = emptyList(),
    ): BudgetUiState =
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
                    envelopes = envelopes,
                    warnings = month.warnings,
                    names = names(categories, accounts, operations, payees),
                )
            }
        }

    fun envelope(
        snapshot: BudgetSnapshot,
        categoryId: CategoryId,
        categories: List<Category>,
        accounts: List<Account>,
        operations: List<Operation> = emptyList(),
        payees: List<Payee> = emptyList(),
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
                    names = names(categories, accounts, operations, payees),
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
        name = category?.displayName().orEmpty(),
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
        icon = category?.icon,
        color = category?.color,
    )

    private fun reference(envelope: ReferenceEnvelope, category: Category?) = EnvelopeUi(
        categoryId = envelope.categoryId,
        name = category?.displayName().orEmpty(),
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
        icon = category?.icon,
        color = category?.color,
    )

    private fun emptyEnvelope(category: Category, month: BudgetMonth): EnvelopeUi {
        val zero = Figure.of(month.mainCurrency, emptyList())
        val active = month is BudgetMonth.Active
        return EnvelopeUi(
            categoryId = category.id,
            name = category.displayName(),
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
            icon = category.icon,
            color = category.color,
        )
    }

    /**
     * Groups by top-level category, ordered by name; "uncategorized" goes last. The top category's own envelope
     * is left out of a group with subcategories while it holds no money: it only titles the group then.
     */
    private fun group(envelopes: List<EnvelopeUi>, categories: Map<CategoryId, Category>): List<EnvelopeGroupUi> {
        val groups = envelopes.groupBy { it.parentId ?: it.categoryId }.map { (topId, members) ->
            val shown = if (members.size > 1) members.filterNot { it.categoryId == topId && it.isEmpty() } else members
            val sorted = shown.sortedWith(compareBy<EnvelopeUi> { it.categoryId != topId }.thenBy { it.name.lowercase() })
            EnvelopeGroupUi(topId, categories[topId]?.displayName().orEmpty(), sorted, hasSubcategories = members.any { it.categoryId != topId })
        }
        return groups.sortedWith(
            compareBy<EnvelopeGroupUi> { it.categoryId == CategoryId.UNCATEGORIZED }.thenBy { it.name.lowercase() },
        )
    }

    private fun names(
        categories: List<Category>,
        accounts: List<Account>,
        operations: List<Operation>,
        payees: List<Payee>,
    ): BudgetNames {
        val payeeNames = payees.associate { it.id to it.name }
        return BudgetNames(
            categories = categories.associate { it.id to it.displayName() },
            accounts = accounts.associate { it.id to it.name },
            operations = operations.associate { operation -> operation.id to note(operation, payeeNames) },
        )
    }

    private fun note(operation: Operation, payeeNames: Map<PayeeId, String>): OperationNote {
        val details = operation.details
        val payeeId = when (details) {
            is OperationDetails.Expense -> details.payeeId
            is OperationDetails.Income -> details.payeeId
            is OperationDetails.Debt -> details.counterpartyId
            is OperationDetails.Transfer -> null
        }
        return OperationNote(
            payee = payeeId?.let(payeeNames::get),
            comment = operation.comment?.takeIf { it.isNotBlank() },
            transferFrom = (details as? OperationDetails.Transfer)?.fromAccountId,
            transferTo = (details as? OperationDetails.Transfer)?.toAccountId,
        )
    }

    private fun EnvelopeUi.isEmpty(): Boolean =
        listOfNotNull(carryover, allocated, activity, available, expected).all { it.lines.isEmpty() && it.total.isZero }

    /** The system envelope keeps its stored name in the database; the screens always call it the same. */
    private fun Category.displayName(): String = if (id == CategoryId.UNCATEGORIZED) UNCATEGORIZED_NAME else name

    private const val UNCATEGORIZED_NAME = "Без категории"
}
