package app.moneta.core.model.operation

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.payee.PayeeId
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.uuid.Uuid

private val account = AccountId(Uuid.parse("00000000-0000-0000-0000-0000000000a1"))
private val usdPurchase = Money(2_500, CurrencyCode("USD"))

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

    @Test
    fun `WHEN expense with original amount but no conversion source created EXPECT InvalidInput`() {
        // Prepare / Do / Check
        assertFailsWith<DomainException.InvalidInput> {
            OperationDetails.Expense(account, 906_250, null, null, usdPurchase, null)
        }
    }

    @Test
    fun `WHEN income with conversion source but no original amount created EXPECT InvalidInput`() {
        // Prepare / Do / Check
        assertFailsWith<DomainException.InvalidInput> {
            OperationDetails.Income(account, 906_250, null, null, null, ConversionSource.CBA)
        }
    }

    @Test
    fun `WHEN expense with zero original amount created EXPECT InvalidInput`() {
        // Prepare / Do / Check
        assertFailsWith<DomainException.InvalidInput> {
            OperationDetails.Expense(account, 906_250, null, null, Money(0, CurrencyCode("USD")), ConversionSource.MANUAL)
        }
    }

    @Test
    fun `WHEN received debt has category EXPECT InvalidInput`() {
        // Prepare / Do / Check
        assertFailsWith<DomainException.InvalidInput> {
            OperationDetails.Debt(account, 20_000, DebtDirection.RECEIVED, PayeeId(Uuid.parse("00000000-0000-0000-0000-0000000000b1")), CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000c1")))
        }
    }
}
