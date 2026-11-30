package app.moneytracker.core.model.operation

import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.common.DomainException
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.uuid.Uuid

private val account = AccountId(Uuid.parse("00000000-0000-0000-0000-0000000000a1"))

class OperationDetailsTest {

    @Test
    fun `WHEN transfer to same account created EXPECT InvalidInput`() {
        // Prepare / Do / Check
        assertFailsWith<DomainException.InvalidInput> {
            OperationDetails.Transfer(account, 100, account, 100, null)
        }
    }

    @Test
    fun `WHEN expense with zero amount created EXPECT InvalidInput`() {
        // Prepare / Do / Check
        assertFailsWith<DomainException.InvalidInput> {
            OperationDetails.Expense(account, 0, null, null)
        }
    }
}
