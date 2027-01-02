package app.moneta.feature.budget.state

import app.moneta.core.budget.BreakdownLine
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.budget.Envelope
import app.moneta.core.budget.ExpectedIncome
import app.moneta.core.budget.Figure
import app.moneta.core.budget.InflowSource
import app.moneta.core.budget.ReferenceEnvelope
import app.moneta.core.budget.overspent
import app.moneta.core.budget.leftByCategory
import app.moneta.core.designsystem.component.TagLabel
import app.moneta.core.designsystem.mapping.tagColorOf
import app.moneta.core.designsystem.text.Words
import app.moneta.core.model.tag.Tag
import app.moneta.core.model.recurring.isOneTime
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import kotlinx.datetime.LocalDate
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.operation.categoryId
import app.moneta.core.model.operation.payeeId
import app.moneta.core.model.operation.primaryAccountId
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
        tags: List<Tag> = emptyList(),
        today: LocalDate? = null,
    ): BudgetUiState =
        when (snapshot) {
            is BudgetSnapshot.NotConfigured ->
                BudgetUiState.NotConfigured(snapshot.missingMainCurrency, snapshot.missingStartMonth)
            is BudgetSnapshot.Ready -> {
                val month = snapshot.month
                val byId = categories.associateBy { it.id }
                val envelopes = envelopesOf(month, byId)
                val expectedOperations = snapshot.expectedIncome.items.mapNotNull { it.operation }
                val builtNames = names(categories, accounts, (operations + expectedOperations).distinctBy { it.id }, payees, rules, tags)
                val free = (month as? BudgetMonth.Active)?.free
                val past = snapshot.previous.map { pastMonth(it, byId) }
                // A category archived since, or «Без категории», may have no envelope this month and figures before.
                val gone = past.flatMap { it.envelopes.filterValues { figures -> !figures.isZero }.keys }.toSet()
                    .minus(envelopes.map { it.categoryId }.toSet())
                    .mapNotNull { id -> byId[id]?.let { emptyEnvelope(it, month, byId) } }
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
                    overspent = (month as? BudgetMonth.Active)?.overspent()?.map { it.categoryId }?.toSet().orEmpty()
                        .let { ids -> envelopes.filter { it.categoryId in ids } },
                    uncategorized = uncategorized(snapshot.uncategorized, month.mainCurrency),
                    past = past,
                    today = today,
                    pastGroups = if (gone.isEmpty()) emptyList() else group(envelopes + gone, byId),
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
                        names, categories, details.kind, details.categoryId(), inflowAccountOf(details), source.date,
                        (item.line as BreakdownLine.ExpectedRecurringLine).original,
                        note(details, source.rule.comment, payeeNames),
                        operationId = null, recurringId = source.rule.id, overdue = item.due,
                    )
                }
            }
        }
        return ExpectedIncomeUi(total, rows)
    }

    private fun uncategorized(lines: List<BreakdownLine.OperationLine>, currency: CurrencyCode): UncategorizedUi? =
        if (lines.isEmpty()) null else UncategorizedUi(lines.size, -lines.map { it.amount }.sum(currency))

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
                OperationKind.DEBT -> MtIcons.DEBT
                else -> "payments"
            },
            date = date,
            amount = original,
            titleIsPhrase = kind != OperationKind.INCOME || category != null || (payee == null && note?.comment == null),
            recurringId = recurringId,
            overdue = overdue,
        )
    }

    /** The budget account an inflow lands on. */
    private fun inflowAccountOf(details: OperationDetails): AccountId = when (details) {
        is OperationDetails.Expense -> details.accountId
        is OperationDetails.Income -> details.accountId
        is OperationDetails.Debt -> details.accountId
        is OperationDetails.Transfer -> details.toAccountId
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

    /** The current tree: a category with at least one subcategory (archived ones too) is a group. */
    private fun roleOf(id: CategoryId, category: Category?, byId: Map<CategoryId, Category>): EnvelopeRole = when {
        byId.values.any { it.parentId == id } -> EnvelopeRole.Pool
        category?.parentId != null -> EnvelopeRole.Child
        else -> EnvelopeRole.Plain
    }

    private fun nameOf(category: Category?): String = category?.displayName().orEmpty()

    private fun groupNameOf(role: EnvelopeRole, category: Category?, byId: Map<CategoryId, Category>): String? = when (role) {
        EnvelopeRole.Pool -> category?.displayName()
        EnvelopeRole.Child -> category?.parentId?.let { byId[it]?.displayName() }
        EnvelopeRole.Plain -> null
    }

    private fun active(envelope: Envelope, category: Category?, byId: Map<CategoryId, Category>): EnvelopeUi {
        val role = roleOf(envelope.categoryId, category, byId)
        return EnvelopeUi(
            categoryId = envelope.categoryId,
            name = nameOf(category),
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
            role = role,
            groupName = groupNameOf(role, category, byId),
            covered = envelope.covered,
            groupReserve = envelope.groupReserve,
            expectedNeedsGroup = envelope.expectedNeedsGroup,
        )
    }

    private fun reference(envelope: ReferenceEnvelope, category: Category?, byId: Map<CategoryId, Category>): EnvelopeUi {
        val role = roleOf(envelope.categoryId, category, byId)
        return EnvelopeUi(
            categoryId = envelope.categoryId,
            name = nameOf(category),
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
            role = role,
            groupName = groupNameOf(role, category, byId),
        )
    }

    private fun visualOf(id: CategoryId, category: Category?, byId: Map<CategoryId, Category>) =
        category?.let { categoryVisualOf(it, byId) } ?: CategoryVisual(iconOrFallback(null), categoryColorOf(null, id))

    private fun emptyEnvelope(category: Category, month: BudgetMonth, byId: Map<CategoryId, Category>): EnvelopeUi {
        val zero = Figure.of(month.mainCurrency, emptyList())
        val active = month is BudgetMonth.Active
        val role = roleOf(category.id, category, byId)
        return EnvelopeUi(
            categoryId = category.id,
            name = nameOf(category),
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
            role = role,
            groupName = groupNameOf(role, category, byId),
            covered = zero.takeIf { active },
            groupReserve = Money.zero(month.mainCurrency).takeIf { active },
        )
    }

    /**
     * Groups by top-level category, ordered by name. «Без категории» is not an envelope of the list (8.6): its spending is
     * sorted out by categorizing the operations; it stays, last, only while it holds money of its own (older data). The top category's own envelope
     * of a group with subcategories is the group's [EnvelopeGroupUi.own], not a row of the list; the totals
     * count it anyway.
     */
    private fun group(envelopes: List<EnvelopeUi>, categories: Map<CategoryId, Category>): List<EnvelopeGroupUi> {
        val left = leftByCategory(envelopes.mapNotNull { e -> e.available?.let { e.categoryId to it.total } }.toMap(), categories.values)
        val groups = envelopes.filter { it.isListed }.groupBy { it.parentId ?: it.categoryId }.map { (topId, members) ->
            val hasSubcategories = categories.values.any { it.parentId == topId }
            val own = members.firstOrNull { it.categoryId == topId }
            val shown = if (hasSubcategories) members.filterNot { it.categoryId == topId } else members
            val sorted = shown.sortedWith(compareBy<EnvelopeUi> { it.categoryId != topId }.thenBy { it.name.lowercase() })
            val currency = members.first().allocated.total.currency
            val children = members.filter { it.role == EnvelopeRole.Child }
            EnvelopeGroupUi(
                categoryId = topId,
                name = categories[topId]?.displayName().orEmpty(),
                envelopes = sorted,
                own = own.takeIf { hasSubcategories },
                hasSubcategories = hasSubcategories,
                visual = own?.visual ?: categories[topId]?.let { categoryVisualOf(it, categories) } ?: members.first().visual,
                available = left[topId],
                allocated = members.map { it.allocated.total }.sum(currency),
                spent = monthSpent(members, currency),
                coveredTotal = children.flatMap { it.covered?.lines.orEmpty() }
                    .filterIsInstance<BreakdownLine.CoveredFromGroupLine>().map { it.amount }.sum(currency),
                uncovered = children.filter { (it.available?.total?.amountMinor ?: 0L) < 0 },
                uncoveredTotal = Money(children.sumOf { maxOf(0L, -(it.available?.total?.amountMinor ?: 0L)) }, currency),
            )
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
        tags: List<Tag> = emptyList(),
    ): BudgetNames {
        val payeeNames = payees.associate { it.id to it.name }
        val byId = categories.associateBy { it.id }
        val tagsById = tags.associateBy { it.id }
        val oneTime = rules.filter { it.isOneTime }.mapTo(mutableSetOf()) { it.id }
        return BudgetNames(
            categories = categories.associate { it.id to it.displayName() },
            accounts = accounts.associate { it.id to it.name },
            visuals = categories.associate { it.id to categoryVisualOf(it, byId) },
            operations = operations.associate { operation ->
                operation.id to note(operation.details, operation.comment, payeeNames).copy(
                    recurring = operation.recurringOperationId.let { it != null && it !in oneTime },
                    reconciled = operation.reconciled,
                    tags = operation.tagIds.mapNotNull(tagsById::get).sortedBy { it.name }.map { TagLabel(it.name, tagColorOf(it.id)) },
                )
            },
            recurring = rules.associate { rule ->
                rule.id to note(rule.details, rule.comment, payeeNames).copy(accountId = rule.details.primaryAccountId())
            },
        )
    }

    private fun note(details: OperationDetails, comment: String?, payeeNames: Map<PayeeId, String>): OperationNote {
        return OperationNote(
            payee = details.payeeId()?.let(payeeNames::get),
            comment = comment?.takeIf { it.isNotBlank() },
            transferFrom = (details as? OperationDetails.Transfer)?.fromAccountId,
            transferTo = (details as? OperationDetails.Transfer)?.toAccountId,
            purchase = (details as? OperationDetails.Expense)?.original ?: (details as? OperationDetails.Income)?.original,
        )
    }

    /** The system envelope keeps its stored name in the database; the screens always call it the same. */
    private fun Category.displayName(): String = if (id == CategoryId.UNCATEGORIZED) UNCATEGORIZED_NAME else name

    private const val UNCATEGORIZED_NAME = Words.NO_CATEGORY
}
