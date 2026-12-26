package app.moneta.core.model.account

import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val meta = RecordMeta(
    Instant.fromEpochMilliseconds(1_700_000_000_000), Instant.fromEpochMilliseconds(1_700_000_000_000), null,
    AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa")),
)
private val date = LocalDate(2026, 11, 1)

private fun account(n: Int, name: String, inBudget: Boolean = true, archived: Boolean = false) = Account(
    AccountId(Uuid.fromLongs(0, n.toLong())), name, AccountType.CARD, AMD, inBudget, archived, Money(0, AMD), date, null, null, meta,
)

private val card = account(1, "card")
private val cash = account(2, "Cash")
private val deposit = account(3, "Deposit", inBudget = false)
private val old = account(4, "Old", archived = true)
private val accounts = listOf(old, deposit, card, cash)
private val today = LocalDate(2026, 12, 26)

private fun expense(n: Int, from: Account, day: LocalDate) = Operation(
    OperationId(Uuid.fromLongs(1, n.toLong())), day, OperationDetails.Expense(from.id, 1_000, null, null), null, emptySet(), null, null, null, meta,
)

class DefaultAccountTest {

    @Test
    fun `WHEN nothing chosen EXPECT first budget account by name ignoring case`() {
        // Prepare
        val expected = card

        // Do
        val actual = DefaultAccount.of(accounts, null, emptyList(), today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an account is chosen EXPECT it`() {
        // Prepare
        val expected = deposit

        // Do
        val actual = DefaultAccount.of(accounts, deposit.id, emptyList(), today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN chosen account is archived EXPECT first budget account`() {
        // Prepare
        val expected = card

        // Do
        val actual = DefaultAccount.of(accounts, old.id, emptyList(), today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN chosen account is gone EXPECT first budget account`() {
        // Prepare
        val expected = card

        // Do
        val actual = DefaultAccount.of(accounts, AccountId(Uuid.fromLongs(0, 99)), emptyList(), today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no budget accounts EXPECT first active account by name`() {
        // Prepare
        val expected = deposit

        // Do
        val actual = DefaultAccount.of(listOf(old, deposit), null, emptyList(), today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only archived accounts EXPECT none`() {
        // Prepare

        // Do
        val actual = DefaultAccount.of(listOf(old), null, emptyList(), today)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN nothing chosen EXPECT budget account with the most recent expenses`() {
        // Prepare
        val operations = listOf(
            expense(1, cash, LocalDate(2026, 12, 1)),
            expense(2, cash, LocalDate(2026, 12, 2)),
            expense(3, card, LocalDate(2026, 12, 20)),
        )
        val expected = cash

        // Do
        val actual = DefaultAccount.of(accounts, null, operations, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an account is chosen and another is spent from more EXPECT the chosen one`() {
        // Prepare
        val operations = listOf(
            expense(1, cash, LocalDate(2026, 12, 1)),
        )
        val expected = card

        // Do
        val actual = DefaultAccount.of(accounts, card.id, operations, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expenses are equal in number EXPECT the account spent from later`() {
        // Prepare
        val operations = listOf(
            expense(1, card, LocalDate(2026, 12, 1)),
            expense(2, cash, LocalDate(2026, 12, 2)),
        )
        val expected = cash

        // Do
        val actual = DefaultAccount.of(accounts, null, operations, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more expenses are older than 90 days EXPECT them not counted`() {
        // Prepare
        val operations = listOf(
            expense(1, card, LocalDate(2026, 9, 26)),
            expense(2, card, LocalDate(2026, 9, 25)),
            expense(3, cash, LocalDate(2026, 9, 27)),
        )
        val expected = cash

        // Do
        val actual = DefaultAccount.of(accounts, null, operations, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more expenses are dated after today EXPECT them not counted`() {
        // Prepare
        val operations = listOf(
            expense(1, card, LocalDate(2026, 12, 27)),
            expense(2, card, LocalDate(2026, 12, 28)),
            expense(3, cash, LocalDate(2026, 12, 26)),
        )
        val expected = cash

        // Do
        val actual = DefaultAccount.of(accounts, null, operations, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN most expenses are from archived and off-budget accounts EXPECT budget account`() {
        // Prepare
        val operations = listOf(
            expense(1, old, LocalDate(2026, 12, 1)),
            expense(2, old, LocalDate(2026, 12, 2)),
            expense(3, deposit, LocalDate(2026, 12, 1)),
            expense(4, deposit, LocalDate(2026, 12, 2)),
            expense(5, cash, LocalDate(2026, 12, 1)),
        )
        val expected = cash

        // Do
        val actual = DefaultAccount.of(accounts, null, operations, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no recent expenses EXPECT first budget account by name`() {
        // Prepare
        val operations = listOf(
            expense(1, cash, LocalDate(2026, 5, 1)),
        )
        val expected = card

        // Do
        val actual = DefaultAccount.of(accounts, null, operations, today)

        // Check
        assertEquals(expected, actual)
    }
}
