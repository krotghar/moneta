package app.moneta.core.model.account

import kotlin.test.Test
import kotlin.test.assertEquals

class AccountTypeTest {

    @Test
    fun `WHEN account types are asked for a bank statement EXPECT only card and bank account have one`() {
        // Prepare
        val expected = listOf(AccountType.CARD, AccountType.BANK_ACCOUNT)

        // Do
        val actual = AccountType.entries.filter { it.hasBankStatement() }

        // Check
        assertEquals(expected, actual)
    }
}
