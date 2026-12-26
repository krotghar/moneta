package app.moneta.feature.accounts.list

import androidx.compose.runtime.saveable.SaverScope
import app.moneta.core.model.account.AccountType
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
        val expected = AccountsDetail.New()

        // Do
        val actual = onAccountsChanged(AccountsDetail.New(), emptySet())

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
    fun `WHEN every detail variant saved and restored EXPECT same details`() {
        // Prepare
        val expected = listOf(
            selectedCard,
            AccountsDetail.Edit("account-1"),
            AccountsDetail.New(),
            AccountsDetail.New(AccountType.LOAN),
            AccountsDetail.Goal("account-1", "goal-1"),
            AccountsDetail.GoalForm("account-1"),
            AccountsDetail.GoalForm("account-1", "goal-1"),
            AccountsDetail.Split("account-1"),
            AccountsDetail.Split("account-1", "goal-1"),
            AccountsDetail.TakeBack("account-1"),
            AccountsDetail.Person("payee-1"),
            AccountsDetail.Debt(),
            AccountsDetail.Debt(payeeId = "payee-1"),
            AccountsDetail.Debt(kind = "GIVE"),
            AccountsDetail.Debt("payee-1", "GIVE"),
        )

        // Do
        val actual = expected.map { detail ->
            AccountsDetailSaver.restore(with(AccountsDetailSaver) { saverScope.save(detail) }!!)
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN detail saved by the previous version restored EXPECT same detail`() {
        // Prepare
        val expected = listOf(AccountsDetail.New(), selectedCard)

        // Do
        val actual = listOf("new", "card:account-1").map { AccountsDetailSaver.restore(it) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account of a goal form is gone from the list EXPECT nothing selected`() {
        // Prepare
        val ids = setOf("account-2")

        // Do
        val actual = onAccountsChanged(AccountsDetail.GoalForm("account-1"), ids)

        // Check
        assertNull(actual)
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
