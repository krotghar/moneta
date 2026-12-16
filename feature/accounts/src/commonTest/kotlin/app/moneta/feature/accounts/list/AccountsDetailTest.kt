package app.moneta.feature.accounts.list

import androidx.compose.runtime.saveable.SaverScope
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private val selectedCard = AccountsDetail.Card("account-1")
private val saverScope = SaverScope { true }
private val accountIds = setOf("account-1", "account-2")

class AccountsDetailTest {
    @Test
    fun `WHEN selected account is in the list EXPECT same detail`() {
        // Prepare
        val expected = selectedCard

        // Do
        val actual = onAccountsChanged(selectedCard, accountIds)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN selected account is gone from the list EXPECT nothing selected`() {
        // Prepare
        val ids = setOf("account-2")

        // Do
        val actual = onAccountsChanged(selectedCard, ids)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN new account form is open and list changes EXPECT form stays`() {
        // Prepare
        val expected = AccountsDetail.New

        // Do
        val actual = onAccountsChanged(AccountsDetail.New, emptySet())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing is selected EXPECT nothing selected`() {
        // Prepare
        val ids = accountIds

        // Do
        val actual = onAccountsChanged(null, ids)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN card detail saved and restored EXPECT same detail`() {
        // Prepare
        val expected = selectedCard

        // Do
        val saved = with(AccountsDetailSaver) { saverScope.save(selectedCard) }!!
        val actual = AccountsDetailSaver.restore(saved)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN new detail saved and restored EXPECT new detail`() {
        // Prepare
        val expected = AccountsDetail.New

        // Do
        val saved = with(AccountsDetailSaver) { saverScope.save(AccountsDetail.New) }!!
        val actual = AccountsDetailSaver.restore(saved)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no detail saved and restored EXPECT nothing selected`() {
        // Prepare
        val detail: AccountsDetail? = null

        // Do
        val saved = with(AccountsDetailSaver) { saverScope.save(detail) }!!
        val actual = AccountsDetailSaver.restore(saved)

        // Check
        assertNull(actual)
    }
}
