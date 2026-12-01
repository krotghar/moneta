package app.moneytracker.feature.accounts.logic

import app.moneytracker.core.model.account.AccountInput
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.feature.accounts.USD
import app.moneytracker.feature.accounts.today
import app.moneytracker.feature.accounts.depositTerms
import kotlin.test.Test
import kotlin.test.assertEquals

private val validForm = AccountForm(
    name = "  Карта USD ",
    type = AccountType.CARD,
    currency = "usd",
    startBalance = "1 240,15",
    startDate = today,
    inBudget = true,
    archived = false,
    loanTerms = depositTerms,
)

class AccountFormTest {

    @Test
    fun `WHEN form is valid EXPECT full account input`() {
        // Prepare
        val expected = AccountFormResult.Valid(
            AccountInput(
                name = "Карта USD",
                type = AccountType.CARD,
                currency = USD,
                inBudget = true,
                archived = false,
                startBalanceMinor = 124_015,
                startDate = today,
                loanTerms = depositTerms,
            ),
        )

        // Do
        val actual = validForm.validate()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN name is blank EXPECT empty name error`() {
        // Prepare
        val expected = AccountFormResult.Invalid(listOf(AccountFormError.EmptyName))

        // Do
        val actual = validForm.copy(name = "   ").validate()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN currency is not three latin letters EXPECT currency error`() {
        // Prepare
        val expected = AccountFormResult.Invalid(listOf(AccountFormError.BadCurrency))

        // Do
        val actual = validForm.copy(currency = "рубль").validate()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN balance is not a number EXPECT balance error`() {
        // Prepare
        val expected = AccountFormResult.Invalid(listOf(AccountFormError.BadBalance))

        // Do
        val actual = validForm.copy(startBalance = "много").validate()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN balance is blank EXPECT zero start balance`() {
        // Prepare
        val expected = 0L

        // Do
        val actual = (validForm.copy(startBalance = "").validate() as AccountFormResult.Valid).input.startBalanceMinor

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN balance is negative with comma EXPECT negative minor units`() {
        // Prepare
        val expected = -50_000L

        // Do
        val actual = (validForm.copy(startBalance = "-500,00").validate() as AccountFormResult.Valid).input.startBalanceMinor

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN start balance has thin space with word joiner EXPECT balance parsed`() {
        // Prepare
        val expected = 124_015L

        // Do
        val actual = (validForm.copy(startBalance = "1\u2009\u2060240,15").validate() as AccountFormResult.Valid).input.startBalanceMinor

        // Check
        assertEquals(expected, actual)
    }
}
