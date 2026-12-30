package app.moneta.feature.accounts.card

import app.moneta.core.designsystem.component.OperationAvatar
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.Money
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.PlannedOccurrence
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.feature.accounts.AMD
import app.moneta.feature.accounts.cashAmd
import app.moneta.feature.accounts.savingsAmdOffBudget
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.plus
import app.moneta.feature.accounts.today
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val categoryMeta = RecordMeta(
    Instant.fromEpochSeconds(0),
    Instant.fromEpochSeconds(0),
    null,
    AuthorId(Uuid.parse("00000000-0000-0000-0000-0000000000a1")),
)
private val homeId = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000031"))
private val internetId = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000032"))
private val home = Category(homeId, null, "Жильё", CategoryKind.EXPENSE, false, false, 2, "home", null, categoryMeta)
private val internet = Category(internetId, homeId, "Интернет", CategoryKind.EXPENSE, false, false, 5, null, null, categoryMeta)
private val categoriesById = listOf(home, internet).associateBy { it.id }
private val accountsById = listOf(cashAmd, savingsAmdOffBudget).associateBy { it.id }
private val recurringMeta = categoryMeta
private val expenseRule = RecurringOperation(
    id = RecurringOperationId(Uuid.parse("00000000-0000-0000-0000-000000000201")),
    details = OperationDetails.Expense(cashAmd.id, 50_000, null, null),
    comment = null,
    rule = RecurrenceRule(today, null, PeriodUnit.MONTH, 1),
    externalRef = null,
    meta = recurringMeta,
)
private val transferOccurrence = PlannedOccurrence(
    expenseRule.copy(details = OperationDetails.Transfer(cashAmd.id, 50_000, savingsAmdOffBudget.id, 50_000, null)),
    today.plus(DatePeriod(days = 1)),
)
private val internetExpense = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000101")), today,
    OperationDetails.Expense(cashAmd.id, 1_000, internetId, null), null, emptySet(), null, null, null, categoryMeta,
)

class AccountOperationsMapperTest {

    @Test
    fun `WHEN an operation has a subcategory without icon EXPECT the row avatar draws the parent's icon and colour`() {
        // Prepare
        val expected = OperationAvatar.Category("home", CategoryColor.Ochre)

        // Do
        val actual = AccountOperationsMapper.map(listOf(internetExpense), cashAmd.id, mapOf(cashAmd.id to cashAmd), categoriesById, today)
            .single().rows.single().avatar

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a transfer rule is awaited EXPECT the card of the source shows minus and the card of the target plus`() {
        // Prepare
        val expected = Money(-50_000, AMD) to Money(50_000, AMD)

        // Do
        val fromSource = AccountOperationsMapper.planned(emptyList(), listOf(transferOccurrence), cashAmd, accountsById, categoriesById, emptyMap(), today)
        val onTarget = AccountOperationsMapper.planned(emptyList(), listOf(transferOccurrence), savingsAmdOffBudget, accountsById, categoriesById, emptyMap(), today)
        val actual = fromSource?.total to onTarget?.total

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an occurrence and a later operation are planned EXPECT rows by date with both effects in the total`() {
        // Prepare
        val expected = listOf("occurrence", "operation") to Money(-51_000, AMD)

        // Do
        val block = AccountOperationsMapper.planned(
            operations = listOf(internetExpense.copy(date = today.plus(DatePeriod(days = 5)))),
            occurrences = listOf(PlannedOccurrence(expenseRule, today.plus(DatePeriod(days = 1)))),
            account = cashAmd,
            accountsById = accountsById,
            categoriesById = categoriesById,
            payeesById = emptyMap(),
            today = today,
        )!!
        val actual = block.rows.map { if (it is AccountPlannedRow.Recurring) "occurrence" else "operation" } to block.total

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a transfer is seen from both accounts EXPECT minus and the target on the source and plus and the source on the target`() {
        // Prepare
        val transfer = internetExpense.copy(details = OperationDetails.Transfer(cashAmd.id, 50_000, savingsAmdOffBudget.id, 50_000, null))
        val expected = listOf(Money(-50_000, AMD) to "Копилка", Money(50_000, AMD) to "Наличные")

        // Do
        val actual = listOf(cashAmd.id, savingsAmdOffBudget.id).map { id ->
            AccountOperationsMapper.map(listOf(transfer), id, accountsById, categoriesById, today).single().rows.single().let { it.effect to it.party }
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a day has expenses and a transfer out and an income EXPECT only the expenses in its spending`() {
        // Prepare
        val transfer = OperationDetails.Transfer(cashAmd.id, 50_000, savingsAmdOffBudget.id, 50_000, null)
        val income = OperationDetails.Income(cashAmd.id, 7_000, null, null)
        val expected = Money(2_000, AMD)

        // Do
        val actual = AccountOperationsMapper.map(
            listOf(internetExpense, internetExpense, internetExpense.copy(details = transfer), internetExpense.copy(details = income)),
            cashAmd.id, accountsById, categoriesById, today,
        ).single().spent

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an expense has a payee EXPECT the row with his name and the amount taken from the account`() {
        // Prepare
        val payee = Payee(PayeeId(Uuid.parse("00000000-0000-0000-0000-000000000301")), "Провайдер", null, categoryMeta)
        val paid = internetExpense.copy(details = OperationDetails.Expense(cashAmd.id, 1_000, internetId, payee.id))
        val expected = Money(-1_000, AMD) to "Провайдер"

        // Do
        val actual = AccountOperationsMapper.map(listOf(paid), cashAmd.id, accountsById, categoriesById, today, mapOf(payee.id to payee))
            .single().rows.single().let { it.effect to it.party }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an expense has no category EXPECT the uncategorized flag`() {
        // Prepare
        val operation = internetExpense.copy(details = OperationDetails.Expense(cashAmd.id, 1_000, null, null))
        val expected = true

        // Do
        val actual = AccountOperationsMapper.map(listOf(operation), cashAmd.id, mapOf(cashAmd.id to cashAmd), categoriesById, today).single().rows.single().isUncategorized

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an income has no category EXPECT no uncategorized flag`() {
        // Prepare
        val operation = internetExpense.copy(details = OperationDetails.Income(cashAmd.id, 1_000, null, null))
        val expected = false

        // Do
        val actual = AccountOperationsMapper.map(listOf(operation), cashAmd.id, mapOf(cashAmd.id to cashAmd), categoriesById, today).single().rows.single().isUncategorized

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a debt is on the account EXPECT the debt flag`() {
        // Prepare
        val operation = internetExpense.copy(details = OperationDetails.Debt(cashAmd.id, 1_000, DebtDirection.GIVEN, PayeeId(Uuid.parse("00000000-0000-0000-0000-000000000301"))))
        val expected = true

        // Do
        val actual = AccountOperationsMapper.map(listOf(operation), cashAmd.id, mapOf(cashAmd.id to cashAmd), categoriesById, today).single().rows.single().isDebt

        // Check
        assertEquals(expected, actual)
    }
}
