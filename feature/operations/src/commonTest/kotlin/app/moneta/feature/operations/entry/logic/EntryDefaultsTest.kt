package app.moneta.feature.operations.entry.logic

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
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.PayeeId
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val author = AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa"))
private val early = RecordMeta(Instant.fromEpochMilliseconds(1_700_000_000_000), Instant.fromEpochMilliseconds(1_700_000_000_000), null, author)
private val late = RecordMeta(Instant.fromEpochMilliseconds(1_800_000_000_000), Instant.fromEpochMilliseconds(1_800_000_000_000), null, author)
private val date = LocalDate(2026, 11, 1)

private val cardId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))
private val cashId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000012"))
private val depositId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000013"))
private val oldId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000014"))

private val card = Account(cardId, "Card", AccountType.CARD, AMD, true, false, Money(0, AMD), date, null, null, early)
private val cash = Account(cashId, "Cash", AccountType.CASH, AMD, true, false, Money(0, AMD), date, null, null, early)
private val deposit = Account(depositId, "Deposit", AccountType.DEPOSIT, AMD, false, false, Money(0, AMD), date, null, null, early)
private val old = Account(oldId, "Old", AccountType.CARD, AMD, true, true, Money(0, AMD), date, null, null, early)
private val accounts = listOf(old, deposit, cash, card)

private val foodId = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000021"))
private val taxiId = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000022"))
private val salaryId = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000023"))
private val bothId = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000024"))
private val archivedId = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000025"))

private val uncategorized = Category(CategoryId.UNCATEGORIZED, null, "Uncategorized", CategoryKind.EXPENSE, false, true, null, null, null, early)
private val food = Category(foodId, null, "Food", CategoryKind.EXPENSE, false, false, null, null, null, early)
private val taxi = Category(taxiId, null, "Taxi", CategoryKind.EXPENSE, false, false, null, null, null, early)
private val salary = Category(salaryId, null, "Salary", CategoryKind.INCOME, false, false, null, null, null, early)
private val both = Category(bothId, null, "Both", CategoryKind.BOTH, false, false, null, null, null, early)
private val archived = Category(archivedId, null, "Archived", CategoryKind.EXPENSE, true, false, null, null, null, early)
private val categories = listOf(uncategorized, taxi, food, salary, both, archived)

private val expenseOnCard = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000031")), date, OperationDetails.Expense(cardId, 100, taxiId, null),
    null, emptySet(), null, null, null, early,
)
private val expenseOnCash = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000032")), date, OperationDetails.Expense(cashId, 100, taxiId, null),
    null, emptySet(), null, null, null, late,
)
private val expenseOnOld = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000033")), date, OperationDetails.Expense(oldId, 100, null, null),
    null, emptySet(), null, null, null, late,
)
private val transferCardToDeposit = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000034")), date, OperationDetails.Transfer(cardId, 100, depositId, 100, null),
    null, emptySet(), null, null, null, early,
)
private val counterpartyId = PayeeId(Uuid.parse("00000000-0000-0000-0000-000000000041"))
private val givenDebtFromFood = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000035")), date,
    OperationDetails.Debt(cardId, 100, DebtDirection.GIVEN, counterpartyId, foodId),
    null, emptySet(), null, null, null, early,
)
private val anotherGivenDebtFromFood = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000036")), date,
    OperationDetails.Debt(cardId, 200, DebtDirection.GIVEN, counterpartyId, foodId),
    null, emptySet(), null, null, null, early,
)

class EntryDefaultsTest {

    @Test
    fun `WHEN no operations EXPECT first budget account by name`() {
        // Prepare
        val expected = card

        // Do
        val actual = EntryDefaults.defaultAccount(accounts, emptyList())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN last operation is on cash EXPECT cash`() {
        // Prepare
        val expected = cash

        // Do
        val actual = EntryDefaults.defaultAccount(accounts, listOf(expenseOnCard, expenseOnCash))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN last operation is a transfer EXPECT account it was sent from`() {
        // Prepare
        val expected = card

        // Do
        val actual = EntryDefaults.defaultAccount(accounts, listOf(transferCardToDeposit.copy(meta = late), expenseOnCash))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN last operation account is archived EXPECT first budget account`() {
        // Prepare
        val expected = card

        // Do
        val actual = EntryDefaults.defaultAccount(accounts, listOf(expenseOnOld))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no budget accounts EXPECT first account by name`() {
        // Prepare
        val expected = deposit

        // Do
        val actual = EntryDefaults.defaultAccount(listOf(old, deposit), emptyList())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN accounts ordered EXPECT most used first, ties by name, archived dropped`() {
        // Prepare
        val expected = listOf(card, cash, deposit)

        // Do
        val actual = EntryDefaults.orderedAccounts(accounts, listOf(expenseOnCard, transferCardToDeposit, expenseOnCash), emptySet())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN archived account is kept EXPECT it in order`() {
        // Prepare
        val expected = listOf(card, cash, deposit, old)

        // Do
        val actual = EntryDefaults.orderedAccounts(accounts, emptyList(), setOf(oldId))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expense categories ranked EXPECT used first, then by name, without system and archived`() {
        // Prepare
        val expected = listOf(taxi, both, food)

        // Do
        val actual = EntryDefaults.rankCategories(categories, listOf(expenseOnCard), CategoryRule.allowedKinds(CategoryMode.Expense))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income categories ranked EXPECT income and both kinds`() {
        // Prepare
        val expected = listOf(both, salary)

        // Do
        val actual = EntryDefaults.rankCategories(categories, emptyList(), CategoryRule.allowedKinds(CategoryMode.Income))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN default category for expense EXPECT most used`() {
        // Prepare
        val expected = taxiId

        // Do
        val actual = EntryDefaults.defaultCategory(categories, listOf(expenseOnCard), CategoryMode.Expense)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN default category for optional transfer category EXPECT none`() {
        // Prepare
        val operations = listOf(expenseOnCard)

        // Do
        val actual = EntryDefaults.defaultCategory(categories, operations, CategoryMode.TransferOptional)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN transfers from card went to deposit EXPECT deposit as target`() {
        // Prepare
        val expected = deposit

        // Do
        val actual = EntryDefaults.defaultTransferTarget(card, accounts, listOf(transferCardToDeposit))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no transfers EXPECT first other account by name`() {
        // Prepare
        val expected = cash

        // Do
        val actual = EntryDefaults.defaultTransferTarget(card, accounts, emptyList())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only one account EXPECT no transfer target`() {
        // Prepare
        val only = listOf(card)

        // Do
        val actual = EntryDefaults.defaultTransferTarget(card, only, emptyList())

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN debts are filed under a category EXPECT they do not count for the default category`() {
        // Prepare
        val operations = listOf(expenseOnCard, givenDebtFromFood, anotherGivenDebtFromFood)
        val expected = taxiId

        // Do
        val actual = EntryDefaults.defaultCategory(categories, operations, CategoryMode.Expense)

        // Check
        assertEquals(expected, actual)
    }
}
