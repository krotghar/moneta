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
}
