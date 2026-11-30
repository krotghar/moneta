package app.moneytracker.feature.operations.entry.logic

import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.core.model.common.AuthorId
import app.moneytracker.core.model.common.RecordMeta
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val meta = RecordMeta(
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    null,
    AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa")),
)
private val budgetAccount =
    Account(AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011")), "Card", AccountType.CARD, AMD, true, false, Money(0, AMD), LocalDate(2026, 1, 1), null, null, meta)
private val offBudgetAccount =
    Account(AccountId(Uuid.parse("00000000-0000-0000-0000-000000000012")), "Deposit", AccountType.DEPOSIT, AMD, false, false, Money(0, AMD), LocalDate(2026, 1, 1), null, null, meta)

class CategoryRuleTest {

    @Test
    fun `WHEN expense EXPECT expense mode`() {
        // Prepare
        val expected = CategoryMode.Expense

        // Do
        val actual = CategoryRule.modeFor(EntryKind.Expense, budgetAccount, null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income EXPECT income mode`() {
        // Prepare
        val expected = CategoryMode.Income

        // Do
        val actual = CategoryRule.modeFor(EntryKind.Income, offBudgetAccount, null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer from budget to off-budget account EXPECT optional category`() {
        // Prepare
        val expected = CategoryMode.TransferOptional

        // Do
        val actual = CategoryRule.modeFor(EntryKind.Transfer, budgetAccount, offBudgetAccount)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer from off-budget to budget account EXPECT no category`() {
        // Prepare
        val expected = CategoryMode.None

        // Do
        val actual = CategoryRule.modeFor(EntryKind.Transfer, offBudgetAccount, budgetAccount)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer between budget accounts EXPECT no category`() {
        // Prepare
        val expected = CategoryMode.None

        // Do
        val actual = CategoryRule.modeFor(EntryKind.Transfer, budgetAccount, budgetAccount)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer between off-budget accounts EXPECT no category`() {
        // Prepare
        val expected = CategoryMode.None

        // Do
        val actual = CategoryRule.modeFor(EntryKind.Transfer, offBudgetAccount, offBudgetAccount)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer without destination EXPECT no category`() {
        // Prepare
        val expected = CategoryMode.None

        // Do
        val actual = CategoryRule.modeFor(EntryKind.Transfer, budgetAccount, null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN kinds allowed for income EXPECT income and both`() {
        // Prepare
        val expected = setOf(CategoryKind.INCOME, CategoryKind.BOTH)

        // Do
        val actual = CategoryRule.allowedKinds(CategoryMode.Income)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN kinds allowed for optional transfer category EXPECT expense and both`() {
        // Prepare
        val expected = setOf(CategoryKind.EXPENSE, CategoryKind.BOTH)

        // Do
        val actual = CategoryRule.allowedKinds(CategoryMode.TransferOptional)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN kinds allowed without category EXPECT none`() {
        // Prepare
        val expected = emptySet<CategoryKind>()

        // Do
        val actual = CategoryRule.allowedKinds(CategoryMode.None)

        // Check
        assertEquals(expected, actual)
    }
}
