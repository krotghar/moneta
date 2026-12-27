package app.moneta.feature.operations.table.logic

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.tag.TagId
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val today = LocalDate(2026, 12, 26)
private val meta = RecordMeta(Instant.fromEpochMilliseconds(0), Instant.fromEpochMilliseconds(0), null, AuthorId(Uuid.fromLongs(9, 9)))

private fun account(number: Long, currency: CurrencyCode = AMD, inBudget: Boolean = true, type: AccountType = AccountType.CARD) = Account(
    AccountId(Uuid.fromLongs(1, number)), "Account $number", type, currency, inBudget, false, Money(0, currency), LocalDate(2026, 1, 1),
    null, null, meta,
)

private val card = account(1)
private val wallet = account(2)
private val dollars = account(3, USD)
private val deposit = account(4, inBudget = false, type = AccountType.DEPOSIT)
private val loan = account(5, inBudget = false, type = AccountType.LOAN)
private val food = Category(CategoryId(Uuid.fromLongs(2, 1)), null, "Food", CategoryKind.EXPENSE, false, false, null, null, null, meta)
private val person = PayeeId(Uuid.fromLongs(3, 1))

private fun operation(number: Long, details: OperationDetails, date: LocalDate = today, reconciled: Boolean = false) = Operation(
    OperationId(Uuid.fromLongs(4, number)), date, details, null, emptySet(), null, null, null, meta, reconciled,
)

private val expenseDetails = OperationDetails.Expense(card.id, 100, null, null)
private val incomeDetails = OperationDetails.Income(card.id, 100, null, null)
private val expense = operation(1, expenseDetails)
private val income = operation(2, incomeDetails)
private val uncategorizedTransfer = operation(3, OperationDetails.Transfer(card.id, 100, loan.id, 100, null))
private val outwardTransfer = operation(4, OperationDetails.Transfer(card.id, 100, deposit.id, 100, null))
private val innerTransfer = operation(5, OperationDetails.Transfer(card.id, 100, wallet.id, 100, null))
private val exchange = operation(6, OperationDetails.Transfer(dollars.id, 100, card.id, 40_000, null))
private val uncategorizedDebt = operation(7, OperationDetails.Debt(card.id, 100, DebtDirection.GIVEN, person))
private val borrowed = operation(8, OperationDetails.Debt(card.id, 100, DebtDirection.RECEIVED, person))
private val foreignExpense = operation(9, expenseDetails.copy(original = Money(1, USD), conversionSource = ConversionSource.MANUAL))
private val reconciledExpense = operation(10, expenseDetails, reconciled = true)
private val futureExpense = operation(11, expenseDetails, date = LocalDate(2026, 12, 27))
private val goalExpense = operation(12, expenseDetails)
private val postedExpense = operation(13, expenseDetails).copy(recurringOperationId = RecurringOperationId(Uuid.fromLongs(5, 1)))
private val dollarExpense = operation(14, expenseDetails.copy(accountId = dollars.id))
private val reconciledTransfer = operation(15, OperationDetails.Transfer(card.id, 100, wallet.id, 100, null), reconciled = true)
private val foreignIncome = operation(16, incomeDetails.copy(original = Money(1, USD), conversionSource = ConversionSource.MANUAL))

private val toFood = FieldEdit.SetCategory(food.id)
private val toWallet = FieldEdit.SetAccount(wallet.id)
private val tagged = FieldEdit.SetTag(TagId(Uuid.fromLongs(6, 1)), on = true)
private val toToday = FieldEdit.SetDate(today)

private fun context(incomeOnly: Boolean) = BulkContext(
    accounts = listOf(card, wallet, dollars, deposit, loan).associateBy { it.id },
    categories = mapOf(food.id to food),
    uncategorized = setOf(uncategorizedTransfer.id, uncategorizedDebt.id),
    goalOperations = setOf(goalExpense.id),
    today = today,
    incomeOnly = incomeOnly,
)

private fun skips(operation: Operation, context: BulkContext): List<BulkSkip?> =
    listOf(toFood, toWallet, tagged, toToday).map { BulkRules.skip(operation, it, context) }

class BulkRulesTest {

    @Test
    fun `WHEN every kind of operation is in a mixed selection EXPECT the matrix of what each takes`() {
        // Prepare
        val context = context(incomeOnly = false)
        val expected = listOf(
            expense to listOf(null, null, null, null),
            income to listOf(BulkSkip.Income, null, null, null),
            uncategorizedTransfer to listOf(null, BulkSkip.Transfer, null, null),
            outwardTransfer to listOf(BulkSkip.Transfer, BulkSkip.Transfer, null, null),
            innerTransfer to listOf(BulkSkip.Transfer, BulkSkip.Transfer, null, null),
            exchange to listOf(BulkSkip.Transfer, BulkSkip.Transfer, null, null),
            uncategorizedDebt to listOf(null, BulkSkip.Debt, null, null),
            borrowed to listOf(BulkSkip.Debt, BulkSkip.Debt, null, null),
            foreignExpense to listOf(null, BulkSkip.Foreign, null, BulkSkip.Foreign),
            reconciledExpense to listOf(null, BulkSkip.Reconciled, null, BulkSkip.Reconciled),
            futureExpense to listOf(null, null, null, BulkSkip.Future),
            goalExpense to listOf(null, BulkSkip.Goal, null, null),
            postedExpense to listOf(null, null, null, null),
            dollarExpense to listOf(null, BulkSkip.OtherCurrency, null, null),
            reconciledTransfer to listOf(BulkSkip.Transfer, BulkSkip.Reconciled, null, BulkSkip.Reconciled),
            foreignIncome to listOf(BulkSkip.Income, BulkSkip.Foreign, null, BulkSkip.Foreign),
        )

        // Do
        val actual = expected.map { (operation, _) -> operation to skips(operation, context) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only incomes are selected EXPECT the category written to them`() {
        // Prepare
        val context = context(incomeOnly = true)
        val expected = listOf<BulkSkip?>(null, null)

        // Do
        val actual = listOf(income, foreignIncome).map { BulkRules.skip(it, toFood, context) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a transfer asked for a category has one by now EXPECT it left alone`() {
        // Prepare
        val categorized = uncategorizedTransfer.copy(details = OperationDetails.Transfer(card.id, 100, loan.id, 100, food.id))
        val expected = BulkSkip.Transfer

        // Do
        val actual = BulkRules.skip(categorized, FieldEdit.SetCategory(null), context(incomeOnly = false))

        // Check
        assertEquals(expected, actual)
    }
}
