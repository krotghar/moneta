package app.moneta.feature.accounts.card

import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.OperationAvatar
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.mapping.PlannedLookup
import app.moneta.core.designsystem.mapping.PlannedOccurrenceUi
import app.moneta.core.designsystem.mapping.PlannedRowUi
import app.moneta.core.designsystem.mapping.PlannedSheetUi
import app.moneta.core.designsystem.mapping.categoryVisualOf
import app.moneta.core.designsystem.mapping.categoryPath
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.PlannedOccurrence
import app.moneta.feature.accounts.logic.NO_CATEGORY
import app.moneta.feature.accounts.logic.budgetMeaning
import kotlinx.datetime.LocalDate

data class AccountOperationRow(
    val id: OperationId,
    val title: String,
    val subtitle: String,
    val avatar: OperationAvatar,
    val amount: Money,
    val amountKind: AmountKind,
    /** What the operation does to this account, signed: a transfer to it is a plus. */
    val effect: Money,
    /** The payee, or the other account of a transfer. */
    val party: String?,
    val isDebt: Boolean = false,
    val isUncategorized: Boolean = false,
)

/**
 * One day of the account history: its header as in the feed and the operations of that day. [spent] — the expenses and
 * the given debts of the day, `null` without them.
 */
data class AccountHistoryDay(val date: LocalDate, val header: String, val rows: List<AccountOperationRow>, val spent: Money?)

/** A row of the «Запланировано» block: an operation dated after today or an awaited occurrence of a recurring rule. */
sealed interface AccountPlannedRow {
    val date: LocalDate
    val key: String

    /** What it does to this account once posted, signed. */
    val effect: Money

    /** An operation dated after today: [badge] is its date. */
    data class Future(val row: AccountOperationRow, val badge: String, override val date: LocalDate) : AccountPlannedRow {
        override val effect: Money get() = row.effect
        override val key: String get() = "operation-${row.id.value}"
    }

    /** An awaited occurrence; its actions are on the row when `row.actionable`, the sheet opens on a tap. */
    data class Recurring(val row: PlannedRowUi, val sheet: PlannedSheetUi, override val effect: Money) : AccountPlannedRow {
        override val date: LocalDate get() = row.date
        override val key: String get() = "occurrence-${row.key.recurringOperationId.value}-${row.key.date}"
    }
}

/** The «Запланировано» block of the card: [total] is the effect of the planned operations on this account. */
data class AccountPlannedBlock(val total: Money, val rows: List<AccountPlannedRow>)

/** Rows of «История операции» in the account card: the operations of one account seen from that account. */
internal object AccountOperationsMapper {

    fun map(
        operations: List<Operation>,
        accountId: AccountId,
        accountsById: Map<AccountId, Account>,
        categoriesById: Map<CategoryId, Category>,
        today: LocalDate,
        payeesById: Map<PayeeId, Payee> = emptyMap(),
    ): List<AccountHistoryDay> = operations
        .groupBy { it.date }
        .map { (date, dayOperations) ->
            val rows = rows(dayOperations, accountId, accountsById, categoriesById, payeesById)
            val spent = rows.filter { it.amountKind == AmountKind.Expense }.map { it.amount }
            AccountHistoryDay(date, RuDates.dayHeader(date, today), rows, spent.takeIf { it.isNotEmpty() }?.reduce(Money::plus))
        }
        .filter { it.rows.isNotEmpty() }

    /**
     * [operations] are dated after [today], [occurrences] are the awaited ones of the rules that touch the account;
     * `null` when there are none. The total is what they do to this account once posted.
     */
    fun planned(
        operations: List<Operation>,
        occurrences: List<PlannedOccurrence>,
        account: Account,
        accountsById: Map<AccountId, Account>,
        categoriesById: Map<CategoryId, Category>,
        payeesById: Map<PayeeId, Payee>,
        today: LocalDate,
    ): AccountPlannedBlock? {
        val lookup = PlannedLookup(accountsById, categoriesById, payeesById)
        val recurring = occurrences.mapNotNull { occurrence ->
            val row = PlannedOccurrenceUi.row(occurrence, today, lookup, forAccount = account.id) ?: return@mapNotNull null
            val sheet = PlannedOccurrenceUi.sheet(occurrence, today, lookup) ?: return@mapNotNull null
            AccountPlannedRow.Recurring(row, sheet, Money(effectOn(occurrence.rule.details, account.id), account.currency))
        }
        val future = operations.mapNotNull { operation ->
            rows(listOf(operation), account.id, accountsById, categoriesById, payeesById).singleOrNull()
                ?.let { AccountPlannedRow.Future(it, RuDates.shortDate(operation.date, today), operation.date) }
        }
        val all: List<AccountPlannedRow> = recurring + future
        if (all.isEmpty()) return null
        return AccountPlannedBlock(Money(all.sumOf { it.effect.amountMinor }, account.currency), all.sortedBy { it.date })
    }

    /** How the operation changes the balance of [accountId], in its currency. */
    private fun effectOn(details: OperationDetails, accountId: AccountId): Long = when (details) {
        is OperationDetails.Expense -> -details.amountMinor
        is OperationDetails.Income -> details.amountMinor
        is OperationDetails.Transfer -> when (accountId) {
            details.fromAccountId -> -details.fromAmountMinor
            details.toAccountId -> details.toAmountMinor
            else -> 0
        }
        is OperationDetails.Debt -> if (details.direction == DebtDirection.GIVEN) -details.amountMinor else details.amountMinor
    }

    private fun rows(
        operations: List<Operation>,
        accountId: AccountId,
        accountsById: Map<AccountId, Account>,
        categoriesById: Map<CategoryId, Category>,
        payeesById: Map<PayeeId, Payee>,
    ): List<AccountOperationRow> = operations.mapNotNull { operation ->
        val details = operation.details
        fun name(id: PayeeId?) = id?.let(payeesById::get)?.name
        val meaning = budgetMeaning(details, accountsById, categoriesById)
        val subtitle = meaning
        when (details) {
            is OperationDetails.Expense -> {
                val currency = accountsById[details.accountId]?.currency ?: return@mapNotNull null
                row(operation, subtitle, details.categoryId, categoriesById, Money(details.amountMinor, currency), AmountKind.Expense, name(details.payeeId))
            }
            is OperationDetails.Income -> {
                val currency = accountsById[details.accountId]?.currency ?: return@mapNotNull null
                row(operation, subtitle, details.categoryId, categoriesById, Money(details.amountMinor, currency), AmountKind.Income, name(details.payeeId))
            }
            is OperationDetails.Transfer -> {
                val from = accountsById[details.fromAccountId]
                val to = accountsById[details.toAccountId]
                val money = if (details.fromAccountId == accountId) {
                    Money(details.fromAmountMinor, (from ?: return@mapNotNull null).currency)
                } else {
                    Money(details.toAmountMinor, (to ?: return@mapNotNull null).currency)
                }
                AccountOperationRow(
                    id = operation.id,
                    title = "${from?.name ?: "?"} → ${to?.name ?: "?"}",
                    subtitle = subtitle,
                    avatar = OperationAvatar.Transfer,
                    amount = money,
                    amountKind = AmountKind.Transfer,
                    effect = Money(effectOn(details, accountId), money.currency),
                    party = (if (details.fromAccountId == accountId) to else from)?.name,
                )
            }
            is OperationDetails.Debt -> {
                val currency = accountsById[details.accountId]?.currency ?: return@mapNotNull null
                AccountOperationRow(
                    id = operation.id,
                    title = "Долг",
                    subtitle = subtitle,
                    avatar = OperationAvatar.Category(MtIcons.DEBT, CategoryColor.Graphite),
                    amount = Money(details.amountMinor, currency),
                    amountKind = if (details.direction == DebtDirection.GIVEN) AmountKind.Expense else AmountKind.Income,
                    effect = Money(effectOn(details, accountId), currency),
                    party = name(details.counterpartyId),
                    isDebt = true,
                )
            }
        }
    }

    private fun row(
        operation: Operation,
        subtitle: String,
        categoryId: CategoryId?,
        categoriesById: Map<CategoryId, Category>,
        amount: Money,
        kind: AmountKind,
        party: String?,
    ): AccountOperationRow {
        val category = categoryId?.let(categoriesById::get)
        return AccountOperationRow(
            id = operation.id,
            title = category?.let { categoryPath(it, categoriesById) } ?: NO_CATEGORY,
            subtitle = subtitle,
            avatar = if (category == null) {
                OperationAvatar.Category(MtIcons.UNCATEGORIZED, CategoryColor.Graphite)
            } else {
                categoryVisualOf(category, categoriesById).let { OperationAvatar.Category(it.icon, it.color) }
            },
            amount = amount,
            amountKind = kind,
            effect = if (kind == AmountKind.Expense) -amount else amount,
            party = party,
            isUncategorized = category == null && kind == AmountKind.Expense,
        )
    }
}
