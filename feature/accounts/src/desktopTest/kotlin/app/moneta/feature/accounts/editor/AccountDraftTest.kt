package app.moneta.feature.accounts.editor

import app.moneta.core.model.account.AccountType
import app.moneta.feature.accounts.logic.AccountForm
import app.moneta.feature.accounts.today
import kotlin.test.Test
import kotlin.test.assertEquals

private val opened = AccountForm(
    name = "Карта",
    type = AccountType.CARD,
    currency = "AMD",
    startBalance = "1000",
    startDate = today,
    inBudget = true,
    archived = false,
    loanTerms = null,
)
private val typed = opened.copy(name = "Копилка")
private val account = opened.copy(baseline = opened)
private val deposit = opened.copy(type = AccountType.DEPOSIT, rate = "9").let { it.copy(baseline = it) }
private val renamedElsewhere = opened.copy(name = "Семейная карта")

class AccountDraftTest {

    @Test
    fun `WHEN nothing typed EXPECT the form follows the account`() {
        // Prepare
        val draft = AccountDraft()
        val expected = renamedElsewhere to false

        // Do
        val actual = draft.value(renamedElsewhere) to draft.dirty(renamedElsewhere)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN text typed EXPECT it kept over a changed account and dirty`() {
        // Prepare
        val draft = AccountDraft()
        val expected = typed to true

        // Do
        draft.edit(typed, opened)
        val actual = draft.value(renamedElsewhere) to draft.dirty(renamedElsewhere)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN typed back to the account EXPECT no draft`() {
        // Prepare
        val draft = AccountDraft()
        draft.edit(typed, opened)
        val expected = renamedElsewhere to false

        // Do
        draft.edit(opened, opened)
        val actual = draft.value(renamedElsewhere) to draft.dirty(opened)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account hidden under an untouched draft field EXPECT only the typed difference counts`() {
        // Prepare
        val draft = AccountDraft()
        draft.edit(typed, opened)
        val expected = false

        // Do
        val actual = draft.dirty(typed.copy(archived = true))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN cleared EXPECT the form follows the account`() {
        // Prepare
        val draft = AccountDraft()
        draft.edit(typed, opened)
        val expected = opened

        // Do
        draft.clear()
        val actual = draft.value(opened)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an untouched field changed elsewhere EXPECT it shown with the typed one`() {
        // Prepare
        val draft = AccountDraft()
        draft.edit(account.copy(name = "Копилка"), account)
        val changed = opened.copy(startBalance = "2000").let { it.copy(baseline = it) }
        val expected = "Копилка" to "2000"

        // Do
        val actual = draft.value(changed).let { it.name to it.startBalance }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the typed field changed elsewhere EXPECT the typed text`() {
        // Prepare
        val draft = AccountDraft()
        draft.edit(account.copy(name = "Копилка"), account)
        val changed = renamedElsewhere.copy(baseline = renamedElsewhere)
        val expected = "Копилка"

        // Do
        val actual = draft.value(changed).name

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN terms typed and type changed elsewhere EXPECT type and terms of the typed form`() {
        // Prepare
        val draft = AccountDraft()
        draft.edit(deposit.copy(rate = "10"), deposit)
        val turnedIntoCard = opened.copy(type = AccountType.CARD).let { it.copy(baseline = it) }
        val expected = AccountType.DEPOSIT to "10"

        // Do
        val actual = draft.value(turnedIntoCard).let { it.type to it.rate }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the same change came from elsewhere EXPECT nothing to lose`() {
        // Prepare
        val draft = AccountDraft()
        draft.edit(account.copy(name = "Семейная карта"), account)
        val changed = renamedElsewhere.copy(baseline = renamedElsewhere)
        val expected = false

        // Do
        val actual = draft.dirty(changed)

        // Check
        assertEquals(expected, actual)
    }
}
