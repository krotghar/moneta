package app.moneta.core.model.account

import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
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

class DefaultAccountTest {

    @Test
    fun `WHEN nothing chosen EXPECT first budget account by name ignoring case`() {
        // Prepare
        val expected = card

        // Do
        val actual = DefaultAccount.of(accounts, null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an account is chosen EXPECT it`() {
        // Prepare
        val expected = deposit

        // Do
        val actual = DefaultAccount.of(accounts, deposit.id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN chosen account is archived EXPECT first budget account`() {
        // Prepare
        val expected = card

        // Do
        val actual = DefaultAccount.of(accounts, old.id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN chosen account is gone EXPECT first budget account`() {
        // Prepare
        val expected = card

        // Do
        val actual = DefaultAccount.of(accounts, AccountId(Uuid.fromLongs(0, 99)))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no budget accounts EXPECT first active account by name`() {
        // Prepare
        val expected = deposit

        // Do
        val actual = DefaultAccount.of(listOf(old, deposit), null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only archived accounts EXPECT none`() {
        // Prepare

        // Do
        val actual = DefaultAccount.of(listOf(old), null)

        // Check
        assertNull(actual)
    }
}
