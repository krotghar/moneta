package app.moneta.feature.operations.table.logic

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.feature.operations.feed.USD
import app.moneta.feature.operations.feed.cafeId
import app.moneta.feature.operations.feed.card
import app.moneta.feature.operations.feed.cardId
import app.moneta.feature.operations.feed.firstOperationId
import app.moneta.feature.operations.feed.homeTagId
import app.moneta.feature.operations.feed.meta
import app.moneta.feature.operations.feed.pizzeriaId
import app.moneta.feature.operations.feed.recurringId
import app.moneta.feature.operations.feed.tripTagId
import app.moneta.feature.operations.feed.usdCard
import app.moneta.feature.operations.feed.usdCardId
import kotlin.uuid.Uuid
import kotlinx.datetime.LocalDate

internal val depositId = AccountId(Uuid.parse("00000000-0000-0000-0000-0000000000a4"))
internal val deposit = card.copy(id = depositId, name = "Вклад", type = AccountType.DEPOSIT, inBudget = false)
internal val cashId = AccountId(Uuid.parse("00000000-0000-0000-0000-0000000000a5"))
internal val cash = card.copy(id = cashId, name = "Наличные", type = AccountType.CASH)
internal val tableAccounts = listOf(card, usdCard, deposit, cash)
internal val accountsById = tableAccounts.associateBy { it.id }

internal val friendId = PayeeId(Uuid.parse("00000000-0000-0000-0000-0000000000b2"))
internal val friend = Payee(friendId, "Аня", null, meta)

internal val expense = Operation(
    id = firstOperationId,
    date = LocalDate(2026, 11, 28),
    details = OperationDetails.Expense(cardId, 500_000, cafeId, pizzeriaId),
    comment = "обед",
    tagIds = setOf(homeTagId, tripTagId),
    recurringOperationId = null,
    originalPayee = null,
    externalRef = null,
    meta = meta,
)
internal val income = expense.copy(details = OperationDetails.Income(cardId, 500_000, null, pizzeriaId))
internal val foreignPurchase = expense.copy(
    details = OperationDetails.Expense(cardId, 780_000, cafeId, pizzeriaId, Money(2_000, USD), ConversionSource.IMPORT),
)
internal val transferOut = expense.copy(details = OperationDetails.Transfer(cardId, 700_000, depositId, 700_000, cafeId))
internal val transferInside = expense.copy(details = OperationDetails.Transfer(cardId, 700_000, cashId, 700_000, null))
internal val transferBack = expense.copy(details = OperationDetails.Transfer(depositId, 700_000, cardId, 700_000, null))
internal val exchange = expense.copy(details = OperationDetails.Transfer(cardId, 780_000, usdCardId, 2_000, null))
internal val givenDebt = expense.copy(details = OperationDetails.Debt(cardId, 300_000, DebtDirection.GIVEN, friendId, cafeId))
internal val givenFromDeposit = expense.copy(details = OperationDetails.Debt(depositId, 300_000, DebtDirection.GIVEN, friendId))
internal val receivedDebt = expense.copy(details = OperationDetails.Debt(cardId, 300_000, DebtDirection.RECEIVED, friendId))
internal val reconciledExpense = expense.copy(reconciled = true)
internal val futureExpense = expense.copy(date = LocalDate(2026, 12, 5))

internal val monthlyRule = RecurringOperation(
    id = recurringId,
    details = OperationDetails.Expense(cardId, 1_200_000, cafeId, pizzeriaId),
    comment = "аренда",
    rule = RecurrenceRule(LocalDate(2026, 9, 28), null, PeriodUnit.MONTH, 1),
    externalRef = null,
    meta = meta,
)
