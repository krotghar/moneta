package app.moneytracker.feature.accounts.card

import app.moneytracker.core.designsystem.component.AmountKind
import app.moneytracker.core.designsystem.component.OperationAvatar
import app.moneytracker.core.designsystem.format.RuDates
import app.moneytracker.core.designsystem.mapping.categoryColorOf
import app.moneytracker.core.designsystem.mapping.categoryPath
import app.moneytracker.core.designsystem.mapping.iconOrFallback
import app.moneytracker.core.designsystem.theme.CategoryColor
import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.DebtDirection
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.feature.accounts.logic.NO_CATEGORY
import app.moneytracker.feature.accounts.logic.budgetMeaning
import kotlinx.datetime.LocalDate

data class AccountOperationRow(
    val id: OperationId,
    val title: String,
    val subtitle: String,
    val avatar: OperationAvatar,
    val amount: Money,
    val amountKind: AmountKind,
)

/** One day of the account history: its header as in the feed and the operations of that day. */
data class AccountHistoryDay(val header: String, val rows: List<AccountOperationRow>)

/** An operation dated after today: [badge] is its date. */
data class AccountPlannedRow(val row: AccountOperationRow, val badge: String)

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
    ): List<AccountHistoryDay> = operations
        .groupBy { it.date }
        .map { (date, dayOperations) ->
            AccountHistoryDay(RuDates.dayHeader(date, today), rows(dayOperations, accountId, accountsById, categoriesById))
        }
        .filter { it.rows.isNotEmpty() }

    /** [operations] are dated after [today]; `null` when there are none. */
    fun planned(
        operations: List<Operation>,
        account: Account,
        accountsById: Map<AccountId, Account>,
        categoriesById: Map<CategoryId, Category>,
        today: LocalDate,
    ): AccountPlannedBlock? {
        if (operations.isEmpty()) return null
        val sorted = operations.sortedBy { it.date }
        val rows = sorted.mapNotNull { operation ->
            rows(listOf(operation), account.id, accountsById, categoriesById).singleOrNull()
                ?.let { AccountPlannedRow(it, RuDates.shortDate(operation.date, today)) }
        }
        val total = sorted.sumOf { effectOn(it, account.id) }
        return AccountPlannedBlock(Money(total, account.currency), rows)
    }

    /** How the operation changes the balance of [accountId], in its currency. */
    private fun effectOn(operation: Operation, accountId: AccountId): Long = when (val details = operation.details) {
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
    ): List<AccountOperationRow> = operations.mapNotNull { operation ->
        val details = operation.details
        val meaning = budgetMeaning(details, accountsById, categoriesById)
        val subtitle = meaning
        when (details) {
            is OperationDetails.Expense -> {
                val currency = accountsById[details.accountId]?.currency ?: return@mapNotNull null
                row(operation, subtitle, details.categoryId, categoriesById, Money(details.amountMinor, currency), AmountKind.Expense)
            }
            is OperationDetails.Income -> {
                val currency = accountsById[details.accountId]?.currency ?: return@mapNotNull null
                row(operation, subtitle, details.categoryId, categoriesById, Money(details.amountMinor, currency), AmountKind.Income)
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
                )
            }
            is OperationDetails.Debt -> {
                val currency = accountsById[details.accountId]?.currency ?: return@mapNotNull null
                AccountOperationRow(
                    id = operation.id,
                    title = "Долг",
                    subtitle = subtitle,
                    avatar = OperationAvatar.Category("handshake", CategoryColor.Graphite),
                    amount = Money(details.amountMinor, currency),
                    amountKind = if (details.direction == DebtDirection.GIVEN) AmountKind.Expense else AmountKind.Income,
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
    ): AccountOperationRow {
        val category = categoryId?.let(categoriesById::get)
        return AccountOperationRow(
            id = operation.id,
            title = category?.let { categoryPath(it, categoriesById) } ?: NO_CATEGORY,
            subtitle = subtitle,
            avatar = if (category == null) {
                OperationAvatar.Category("help", CategoryColor.Graphite)
            } else {
                OperationAvatar.Category(iconOrFallback(category.icon), categoryColorOf(category.color, category.id))
            },
            amount = amount,
            amountKind = kind,
        )
    }
}
