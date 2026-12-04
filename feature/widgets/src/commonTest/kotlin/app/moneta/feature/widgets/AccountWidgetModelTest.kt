package app.moneta.feature.widgets

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountBalance
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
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
private val USD = CurrencyCode("USD")
private val day = LocalDate(2026, 11, 18)
private val meta = RecordMeta(Instant.fromEpochSeconds(0), Instant.fromEpochSeconds(0), null, AuthorId(Uuid.parse("00000000-0000-0000-0000-0000000000aa")))

private val idA = AccountId(Uuid.parse("00000000-0000-0000-0000-0000000000a1"))
private val idB = AccountId(Uuid.parse("00000000-0000-0000-0000-0000000000b2"))
private val idC = AccountId(Uuid.parse("00000000-0000-0000-0000-0000000000c3"))
private val idArchived = AccountId(Uuid.parse("00000000-0000-0000-0000-0000000000d4"))
private val idOffBudget = AccountId(Uuid.parse("00000000-0000-0000-0000-0000000000e5"))
private val idGone = AccountId(Uuid.parse("00000000-0000-0000-0000-0000000000f6"))

private val accountA = Account(idA, "Карта", AccountType.CARD, AMD, true, false, Money(7_00, AMD), day, null, null, meta)
private val accountB = Account(idB, "Наличные", AccountType.CASH, USD, true, false, Money(0, USD), day, null, null, meta)
private val accountC = Account(idC, "Вклад", AccountType.DEPOSIT, AMD, true, false, Money(0, AMD), day, null, null, meta)
private val accountArchived = Account(idArchived, "Старая", AccountType.CARD, AMD, true, true, Money(0, AMD), day, null, null, meta)
private val accountOffBudget = Account(idOffBudget, "Копилка", AccountType.BANK_ACCOUNT, AMD, false, false, Money(0, AMD), day, null, null, meta)

private val lineA = AccountLine(idA, "Карта", AccountType.CARD, Money(412_850_00, AMD))
private val lineB = AccountLine(idB, "Наличные", AccountType.CASH, Money(124_015, USD))
private val lineC = AccountLine(idC, "Вклад", AccountType.DEPOSIT, Money(0, AMD))
private val lines = listOf(lineA, lineB, lineC)

class AccountWidgetModelTest {
    @Test
    fun `WHEN accounts include archived and off-budget ones EXPECT only budget accounts in the input order`() {
        // Prepare
        val accounts = listOf(accountB, accountArchived, accountOffBudget, accountA)
        val balances = listOf(AccountBalance(idA, Money(10_00, AMD)), AccountBalance(idB, Money(5_00, USD)))
        val expected = listOf(
            AccountLine(idB, "Наличные", AccountType.CASH, Money(5_00, USD)),
            AccountLine(idA, "Карта", AccountType.CARD, Money(10_00, AMD)),
        )

        // Do
        val actual = accountLinesOf(accounts, balances)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an account has no balance row EXPECT its start balance`() {
        // Prepare
        val expected = listOf(AccountLine(idA, "Карта", AccountType.CARD, Money(7_00, AMD)))

        // Do
        val actual = accountLinesOf(listOf(accountA), emptyList())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no account is stored EXPECT the first one`() {
        // Do
        val actual = resolveAccount(lines, storedId = null)

        // Check
        assertEquals(lineA, actual)
    }

    @Test
    fun `WHEN the stored account is a budget one EXPECT it`() {
        // Do
        val actual = resolveAccount(lines, storedId = idB.value.toString())

        // Check
        assertEquals(lineB, actual)
    }

    @Test
    fun `WHEN the stored account was deleted EXPECT the first one`() {
        // Do
        val actual = resolveAccount(lines, storedId = idGone.value.toString())

        // Check
        assertEquals(lineA, actual)
    }

    @Test
    fun `WHEN the stored account was archived EXPECT the first budget one`() {
        // Prepare
        val budgetLines = accountLinesOf(listOf(accountA, accountArchived, accountB), emptyList())
        val expectedLine = AccountLine(idA, "Карта", AccountType.CARD, Money(7_00, AMD))

        // Do
        val actual = resolveAccount(budgetLines, storedId = idArchived.value.toString())

        // Check
        assertEquals(expectedLine, actual)
    }

    @Test
    fun `WHEN the stored account left the budget EXPECT the first budget one`() {
        // Prepare
        val budgetLines = accountLinesOf(listOf(accountA, accountOffBudget, accountB), emptyList())
        val expectedLine = AccountLine(idA, "Карта", AccountType.CARD, Money(7_00, AMD))

        // Do
        val actual = resolveAccount(budgetLines, storedId = idOffBudget.value.toString())

        // Check
        assertEquals(expectedLine, actual)
    }

    @Test
    fun `WHEN the stored account returns to the budget EXPECT it shown again`() {
        // Prepare
        val stored = idOffBudget.value.toString()
        val without = accountLinesOf(listOf(accountA, accountOffBudget), emptyList())
        val offBudgetBack = accountOffBudget.copy(inBudget = true)
        val with = accountLinesOf(listOf(accountA, offBudgetBack), emptyList())
        val expected = listOf(idA, idOffBudget)

        // Do
        val actual = listOf(resolveAccount(without, stored)?.id, resolveAccount(with, stored)?.id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there are no budget accounts EXPECT no account`() {
        // Do
        val actual = resolveAccount(emptyList(), storedId = idA.value.toString())

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN the first account is shown EXPECT the second next`() {
        // Do
        val actual = nextAccountId(lines, storedId = idA.value.toString())

        // Check
        assertEquals(idB, actual)
    }

    @Test
    fun `WHEN the second account is shown EXPECT the third next`() {
        // Do
        val actual = nextAccountId(lines, storedId = idB.value.toString())

        // Check
        assertEquals(idC, actual)
    }

    @Test
    fun `WHEN the last account is shown EXPECT the first next`() {
        // Do
        val actual = nextAccountId(lines, storedId = idC.value.toString())

        // Check
        assertEquals(idA, actual)
    }

    @Test
    fun `WHEN there is one account EXPECT the same one next`() {
        // Do
        val actual = nextAccountId(listOf(lineA), storedId = idA.value.toString())

        // Check
        assertEquals(idA, actual)
    }

    @Test
    fun `WHEN the stored account is gone EXPECT the second next after the shown first`() {
        // Do
        val actual = nextAccountId(lines, storedId = idGone.value.toString())

        // Check
        assertEquals(idB, actual)
    }

    @Test
    fun `WHEN no account is stored EXPECT the second next`() {
        // Do
        val actual = nextAccountId(lines, storedId = null)

        // Check
        assertEquals(idB, actual)
    }

    @Test
    fun `WHEN there are no budget accounts EXPECT no next account`() {
        // Do
        val actual = nextAccountId(emptyList(), storedId = null)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN the balance is in dollars with cents EXPECT minor units, six-per-em space and no-break sign gap`() {
        // Prepare
        val expected = "1 ⁠240,15 $"

        // Do
        val actual = (accountWidgetUi(listOf(lineB), idB.value.toString(), hidden = false) as AccountWidgetUi.Shown).balance

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the balance in dollars has zero cents EXPECT them shown`() {
        // Prepare
        val line = AccountLine(idB, "Наличные", AccountType.CASH, Money(124_000, USD))
        val expected = "1\u2006\u2060240,00\u00A0$"

        // Do
        val actual = (accountWidgetUi(listOf(line), idB.value.toString(), hidden = false) as AccountWidgetUi.Shown).balance

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the balance in drams has zero minor units EXPECT them hidden`() {
        // Prepare
        val expected = "412 ⁠850 ֏"

        // Do
        val actual = (accountWidgetUi(listOf(lineA), idA.value.toString(), hidden = false) as AccountWidgetUi.Shown).balance

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the balance in drams has minor units EXPECT them shown`() {
        // Prepare
        val line = AccountLine(idA, "Карта", AccountType.CARD, Money(1_234_550, AMD))
        val expected = "12 ⁠345,50 ֏"

        // Do
        val actual = (accountWidgetUi(listOf(line), idA.value.toString(), hidden = false) as AccountWidgetUi.Shown).balance

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the balance is negative EXPECT minus U+2212 and the error flag`() {
        // Prepare
        val line = AccountLine(idA, "Карта", AccountType.CARD, Money(-5_600_000, AMD))
        val expected = AccountWidgetUi.Shown(
            accountId = idA,
            name = "Карта",
            type = AccountType.CARD,
            balance = "−56 ⁠000 ֏",
            negative = true,
            hidden = false,
            nameDescription = "Счёт Карта. Нажмите, чтобы переключить на следующий",
            balanceDescription = "Баланс −56 ⁠000 ֏",
            plusDescription = "Новый расход с Карта",
        )

        // Do
        val actual = accountWidgetUi(listOf(line), idA.value.toString(), hidden = false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the balance is hidden EXPECT dots, the currency sign and the show hint`() {
        // Prepare
        val expected = AccountWidgetUi.Shown(
            accountId = idB,
            name = "Наличные",
            type = AccountType.CASH,
            balance = "••• $",
            negative = false,
            hidden = true,
            nameDescription = "Счёт Наличные. Нажмите, чтобы переключить на следующий",
            balanceDescription = "Баланс скрыт. Нажмите, чтобы показать",
            plusDescription = "Новый расход с Наличные",
        )

        // Do
        val actual = accountWidgetUi(listOf(lineB), idB.value.toString(), hidden = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a negative balance is hidden EXPECT no error flag`() {
        // Prepare
        val line = AccountLine(idA, "Карта", AccountType.CARD, Money(-5_600_000, AMD))

        // Do
        val actual = (accountWidgetUi(listOf(line), idA.value.toString(), hidden = true) as AccountWidgetUi.Shown).negative

        // Check
        assertEquals(false, actual)
    }

    @Test
    fun `WHEN there are no budget accounts EXPECT the empty state`() {
        // Do
        val actual = accountWidgetUi(emptyList(), storedId = null, hidden = false)

        // Check
        assertEquals(AccountWidgetUi.NoAccounts, actual)
    }
}
