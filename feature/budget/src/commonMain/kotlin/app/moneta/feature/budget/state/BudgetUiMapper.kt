package app.moneta.feature.budget.state

import app.moneta.core.budget.BreakdownLine
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.budget.Envelope
import app.moneta.core.budget.ExpectedIncome
import app.moneta.core.budget.Figure
import app.moneta.core.budget.InflowSource
import app.moneta.core.budget.ReferenceEnvelope
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import kotlinx.datetime.LocalDate
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.mapping.categoryColorOf
import app.moneta.core.designsystem.mapping.categoryVisualOf
import app.moneta.core.designsystem.mapping.iconOrFallback
import app.moneta.core.designsystem.mapping.CategoryVisual
import app.moneta.feature.budget.ui.titleOf

internal object BudgetUiMapper {

    fun budget(
        snapshot: BudgetSnapshot,
        categories: List<Category>,
        accounts: List<Account>,
        operations: List<Operation> = emptyList(),
        payees: List<Payee> = emptyList(),
        rules: List<RecurringOperation> = emptyList(),
    ): BudgetUiState =
        when (snapshot) {
            is BudgetSnapshot.NotConfigured ->
                BudgetUiState.NotConfigured(snapshot.missingMainCurrency, snapshot.missingStartMonth)
            is BudgetSnapshot.Ready -> {
                val month = snapshot.month
                val byId = categories.associateBy { it.id }
                val envelopes = envelopesOf(month, byId)
                val expectedOperations = snapshot.expectedIncome.items.mapNotNull { it.operation }
                val builtNames = names(categories, accounts, (operations + expectedOperations).distinctBy { it.id }, payees, rules)
                val free = (month as? BudgetMonth.Active)?.free
                BudgetUiState.Ready(
                    month = month.month,
                    startMonth = month.startMonth,
                    mainCurrency = month.mainCurrency,
                    isBeforeStart = month is BudgetMonth.BeforeStart,
                    free = free,
                    groups = group(envelopes, byId),
                    envelopes = envelopes,
                    warnings = month.warnings,
                    names = builtNames,
                    expected = expected(snapshot.expectedIncome, free, builtNames, byId, payees.associate { it.id to it.name }),
                )
            }
        }

    private fun expected(
        income: ExpectedIncome,
        free: Figure?,
        names: BudgetNames,
        categories: Map<CategoryId, Category>,
        payeeNames: Map<PayeeId, String>,
    ): ExpectedIncomeUi? {
        val total = income.total
        if (free == null || total == null || income.items.isEmpty()) return null
        val freeAfter = free.total + total
        val verdict = when {
            free.total.amountMinor >= 0 -> null
            freeAfter.amountMinor >= 0 -> ExpectedVerdict.Covers
            else -> ExpectedVerdict.Short(freeAfter)
        }
        val rows = income.items.map { item ->
            when (val source = item.source) {
                is InflowSource.FromOperation -> {
                    val line = item.line as BreakdownLine.OperationLine
                    expectedRow(
                        names, categories, line.kind, line.categoryId, line.accountId, line.date, line.original,
                        names.operations[line.operationId],
                        operationId = line.operationId, recurringId = null, overdue = false,
                    )
                }
                is InflowSource.FromRecurring -> {
                    val details = source.rule.details
                    expectedRow(
                        names, categories, details.kind, categoryOf(details), inflowAccountOf(details), source.date,
                        (item.line as BreakdownLine.ExpectedRecurringLine).original,
                        note(details, source.rule.comment, payeeNames),
                        operationId = null, recurringId = source.rule.id, overdue = item.due,
                        postable = details !is OperationDetails.Debt,
                    )
                }
            }
        }
        return ExpectedIncomeUi(total, rows, freeAfter, verdict)
    }

    private fun expectedRow(
        names: BudgetNames,
        categories: Map<CategoryId, Category>,
        kind: OperationKind,
        categoryId: CategoryId?,
        accountId: AccountId,
        date: LocalDate,
        original: Money,
        note: OperationNote?,
        operationId: OperationId?,
        recurringId: RecurringOperationId?,
        overdue: Boolean,
        postable: Boolean = true,
    ): ExpectedRowUi {
        val title = titleOf(kind, categoryId, note, names, incoming = true)
        val payee = note?.payee
        val category = categoryId?.let(names.categories::get)
        return ExpectedRowUi(
            operationId = operationId,
            title = title,
            subtitle = listOfNotNull(
                payee?.takeIf { kind == OperationKind.INCOME && it != title },
                names.accounts[accountId],
            ).joinToString(" · "),
            icon = categoryId?.let(categories::get)?.let { categoryVisualOf(it, categories).icon } ?: when (kind) {
                OperationKind.TRANSFER -> MtIcons.TRANSFER
                OperationKind.DEBT -> "handshake"
                else -> "payments"
            },
            date = date,
            amount = original,
            titleIsPhrase = kind != OperationKind.INCOME || category != null || (payee == null && note?.comment == null),
            recurringId = recurringId,
            overdue = overdue,
            postable = postable,
        )
    }

    private fun categoryOf(details: OperationDetails): CategoryId? = when (details) {
        is OperationDetails.Expense -> details.categoryId
        is OperationDetails.Income -> details.categoryId
        is OperationDetails.Transfer -> details.categoryId
        is OperationDetails.Debt -> null
    }

    /** The budget account an inflow lands on. */
    private fun inflowAccountOf(details: OperationDetails): AccountId = when (details) {
        is OperationDetails.Expense -> details.accountId
        is OperationDetails.Income -> details.accountId
        is OperationDetails.Debt -> details.accountId
        is OperationDetails.Transfer -> details.toAccountId
    }

    /** The budget account an outflow leaves from. */
    private fun outflowAccountOf(details: OperationDetails): AccountId = when (details) {
        is OperationDetails.Expense -> details.accountId
        is OperationDetails.Income -> details.accountId
        is OperationDetails.Debt -> details.accountId
        is OperationDetails.Transfer -> details.fromAccountId
    }

    fun envelope(
        snapshot: BudgetSnapshot,
        categoryId: CategoryId,
        categories: List<Category>,
        accounts: List<Account>,
        operations: List<Operation> = emptyList(),
        payees: List<Payee> = emptyList(),
        rules: List<RecurringOperation> = emptyList(),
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
                    ?: emptyEnvelope(category, month, byId)
                EnvelopeUiState.Ready(
                    month = month.month,
                    mainCurrency = month.mainCurrency,
                    isBeforeStart = month is BudgetMonth.BeforeStart,
                    envelope = envelope,
                    warnings = month.warnings,
                    names = names(categories, accounts, operations, payees, rules),
                )
            }
        }
    }

    private fun envelopesOf(month: BudgetMonth, categories: Map<CategoryId, Category>): List<EnvelopeUi> =
        when (month) {
            is BudgetMonth.Active -> month.envelopes.map { active(it, categories[it.categoryId], categories) }
            is BudgetMonth.BeforeStart -> month.envelopes.map { reference(it, categories[it.categoryId], categories) }
        }

    private fun active(envelope: Envelope, category: Category?, byId: Map<CategoryId, Category>) = EnvelopeUi(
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
        visual = visualOf(envelope.categoryId, category, byId),
    )

    private fun reference(envelope: ReferenceEnvelope, category: Category?, byId: Map<CategoryId, Category>) = EnvelopeUi(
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
        visual = visualOf(envelope.categoryId, category, byId),
    )

    private fun visualOf(id: CategoryId, category: Category?, byId: Map<CategoryId, Category>) =
        category?.let { categoryVisualOf(it, byId) } ?: CategoryVisual(iconOrFallback(null), categoryColorOf(null, id))

    private fun emptyEnvelope(category: Category, month: BudgetMonth, byId: Map<CategoryId, Category>): EnvelopeUi {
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
            visual = categoryVisualOf(category, byId),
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
        rules: List<RecurringOperation> = emptyList(),
    ): BudgetNames {
        val payeeNames = payees.associate { it.id to it.name }
        return BudgetNames(
            categories = categories.associate { it.id to it.displayName() },
            accounts = accounts.associate { it.id to it.name },
            operations = operations.associate { operation -> operation.id to note(operation.details, operation.comment, payeeNames) },
            recurring = rules.associate { rule ->
                rule.id to note(rule.details, rule.comment, payeeNames).copy(accountId = outflowAccountOf(rule.details))
            },
            debtRules = rules.filter { it.details is OperationDetails.Debt }.mapTo(mutableSetOf()) { it.id },
        )
    }

    private fun note(details: OperationDetails, comment: String?, payeeNames: Map<PayeeId, String>): OperationNote {
        val payeeId = when (details) {
            is OperationDetails.Expense -> details.payeeId
            is OperationDetails.Income -> details.payeeId
            is OperationDetails.Debt -> details.counterpartyId
            is OperationDetails.Transfer -> null
        }
        return OperationNote(
            payee = payeeId?.let(payeeNames::get),
            comment = comment?.takeIf { it.isNotBlank() },
            transferFrom = (details as? OperationDetails.Transfer)?.fromAccountId,
            transferTo = (details as? OperationDetails.Transfer)?.toAccountId,
            purchase = (details as? OperationDetails.Expense)?.original ?: (details as? OperationDetails.Income)?.original,
        )
    }

    private fun EnvelopeUi.isEmpty(): Boolean =
        listOfNotNull(carryover, allocated, activity, available, expected).all { it.lines.isEmpty() && it.total.isZero }

    /** The system envelope keeps its stored name in the database; the screens always call it the same. */
    private fun Category.displayName(): String = if (id == CategoryId.UNCATEGORIZED) UNCATEGORIZED_NAME else name

    private const val UNCATEGORIZED_NAME = "Без категории"
}
