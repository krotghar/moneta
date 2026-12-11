package app.moneta.feature.accounts.logic

import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.LoanPaymentKind
import app.moneta.core.model.account.LoanPlan
import app.moneta.core.model.account.LoanTerms
import app.moneta.core.model.account.PaymentSystem
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.rate.Bank
import app.moneta.feature.accounts.AMD
import app.moneta.feature.accounts.cashAmd
import app.moneta.feature.accounts.USD
import app.moneta.feature.accounts.today
import app.moneta.feature.accounts.depositTerms
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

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

private val depositForm = AccountForm(
    name = "Накопительный",
    type = AccountType.DEPOSIT,
    currency = "AMD",
    startBalance = "2 000 000",
    startDate = LocalDate(2025, 6, 15),
    inBudget = false,
    archived = false,
    loanTerms = null,
    rate = "9",
    goalOn = false,
)

private val depositTerms9 = LoanTerms(FixedDecimal.parse("9"), LocalDate(2025, 6, 15), null, null, true, 1, PeriodUnit.MONTH)

private val importedLoanTerms = LoanTerms(FixedDecimal.parse("14"), LocalDate(2024, 10, 31), 1800, PeriodUnit.DAY, true, 1, PeriodUnit.MONTH)
private val weeklyDepositTerms = LoanTerms(FixedDecimal.parse("9"), LocalDate(2025, 6, 15), 52, PeriodUnit.WEEK, false, 2, PeriodUnit.WEEK)

private val depositInput = AccountInput(
    name = "Накопительный",
    type = AccountType.DEPOSIT,
    currency = AMD,
    inBudget = false,
    archived = false,
    startBalanceMinor = 200_000_000,
    startDate = LocalDate(2025, 6, 15),
    loanTerms = null,
)

private val loanForm = AccountForm(
    name = "Автокредит",
    type = AccountType.LOAN,
    currency = "AMD",
    startBalance = "",
    startDate = today,
    inBudget = false,
    archived = false,
    loanTerms = null,
    rate = "14",
    loanAmount = "3 000 000",
    issued = YearMonth(2024, Month.OCTOBER),
    termMonths = "60",
    payDay = 20,
    manualPayment = "64 300",
)

private val loanInput = AccountInput(
    name = "Автокредит",
    type = AccountType.LOAN,
    currency = AMD,
    inBudget = false,
    archived = false,
    startBalanceMinor = 0,
    startDate = today,
    loanTerms = null,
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
    fun `WHEN start balance has six-per-em space with word joiner EXPECT balance parsed`() {
        // Prepare
        val expected = 124_015L

        // Do
        val actual = (validForm.copy(startBalance = "1\u2006\u2060240,15").validate() as AccountFormResult.Valid).input.startBalanceMinor

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account has a bank and payment system EXPECT form carries them`() {
        // Prepare
        val account = cashAmd.copy(type = AccountType.CARD, rateBank = Bank.IDBANK, paymentSystem = PaymentSystem.MASTERCARD)
        val expected = Pair(Bank.IDBANK, PaymentChoice.Mastercard)

        // Do
        val form = AccountForm.of(account)
        val actual = Pair(form.rateBank, form.paymentChoice)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account has no payment system EXPECT none chosen`() {
        // Prepare
        val expected = PaymentChoice.None

        // Do
        val actual = AccountForm.of(cashAmd.copy(type = AccountType.CARD)).paymentChoice

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN card has bank and Visa EXPECT both stored`() {
        // Prepare
        val expected = Pair<Bank?, PaymentSystem?>(Bank.ARDSHINBANK, PaymentSystem.VISA)

        // Do
        val actual = validForm.copy(rateBank = Bank.ARDSHINBANK, paymentChoice = PaymentChoice.Visa).rateSettings()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account is not a card EXPECT no bank and no payment system`() {
        // Prepare
        val expected = Pair<Bank?, PaymentSystem?>(null, null)

        // Do
        val actual = validForm.copy(type = AccountType.CASH, rateBank = Bank.IDBANK, paymentChoice = PaymentChoice.Visa).rateSettings()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN other payment system chosen EXPECT it stored as not set`() {
        // Prepare
        val expected = Pair<Bank?, PaymentSystem?>(Bank.IDBANK, null)

        // Do
        val actual = validForm.copy(rateBank = Bank.IDBANK, paymentChoice = PaymentChoice.Other).rateSettings()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN new loan form is not touched EXPECT savings off`() {
        // Prepare
        val expected = false

        // Do
        val actual = validForm.copy(type = AccountType.LOAN).savingsOn()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN new card form is not touched EXPECT savings on`() {
        // Prepare
        val expected = true

        // Do
        val actual = validForm.savingsOn()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN savings switched on explicitly for a loan EXPECT savings on`() {
        // Prepare
        val expected = true

        // Do
        val actual = validForm.copy(type = AccountType.LOAN, countInSavings = true).savingsOn()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN form built from account that is out of savings EXPECT savings off`() {
        // Prepare
        val expected = false

        // Do
        val actual = AccountForm.of(cashAmd.copy(countInSavings = false)).savingsOn()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit form has rate end date and monthly capitalization EXPECT terms with months and payoff`() {
        // Prepare
        val form = depositForm.copy(depositEnd = LocalDate(2027, 6, 15))
        val expected = AccountFormResult.Valid(
            input = depositInput.copy(
                loanTerms = LoanTerms(FixedDecimal.parse("9"), LocalDate(2025, 6, 15), 24, PeriodUnit.MONTH, true, 1, PeriodUnit.MONTH),
            ),
        )

        // Do
        val actual = form.validate()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit form has no end and pays at the end EXPECT terms without period and payoff`() {
        // Prepare
        val form = depositForm.copy(payoff = PayoffChoice.AtEnd, capitalize = false)
        val expected = AccountFormResult.Valid(
            input = depositInput.copy(
                loanTerms = LoanTerms(FixedDecimal.parse("9"), LocalDate(2025, 6, 15), null, null, false, null, null),
            ),
        )

        // Do
        val actual = form.validate()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit rate is blank EXPECT no terms`() {
        // Prepare
        val expected = AccountFormResult.Valid(input = depositInput.copy(loanTerms = null))

        // Do
        val actual = depositForm.copy(rate = "").validate()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rate is above one hundred EXPECT rate error`() {
        // Prepare
        val expected = AccountFormResult.Invalid(listOf(AccountFormError.BadRate))

        // Do
        val actual = depositForm.copy(rate = "100,5").validate()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit ends before it opens EXPECT end date error`() {
        // Prepare
        val expected = AccountFormResult.Invalid(listOf(AccountFormError.BadDepositEnd))

        // Do
        val actual = depositForm.copy(depositEnd = LocalDate(2025, 6, 15)).validate()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit has a goal EXPECT goal with amount and date`() {
        // Prepare
        val form = depositForm.copy(goalOn = true, goalAmount = "3 000 000", goalDate = LocalDate(2027, 6, 15))
        val expected = AccountGoal(300_000_000, LocalDate(2027, 6, 15))

        // Do
        val actual = (form.validate() as AccountFormResult.Valid).goal

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit goal switch is untouched and amount blank EXPECT no goal`() {
        // Prepare
        val expected = AccountFormResult.Valid(input = depositInput.copy(loanTerms = depositTerms9))

        // Do
        val actual = depositForm.copy(goalOn = null, goalAmount = "").validate()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit goal is switched on and amount blank EXPECT goal amount error`() {
        // Prepare
        val expected = AccountFormResult.Invalid(listOf(AccountFormError.BadGoalAmount))

        // Do
        val actual = depositForm.copy(goalOn = true, goalAmount = "").validate()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit goal is switched off EXPECT no goal`() {
        // Prepare
        val form = depositForm.copy(goalOn = false, goalAmount = "3 000 000")

        // Do
        val actual = (form.validate() as AccountFormResult.Valid).goal

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN card goal is switched on EXPECT goal stored`() {
        // Prepare
        val form = validForm.copy(goalOn = true, goalAmount = "100 000")
        val expected = AccountGoal(10_000_000, null)

        // Do
        val actual = (form.validate() as AccountFormResult.Valid).goal

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN type is loan and goal is on EXPECT no goal`() {
        // Prepare
        val form = loanForm.copy(goalOn = true, goalAmount = "100 000")

        // Do
        val actual = (form.validate() as AccountFormResult.Valid).goal

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN loan form is filled EXPECT terms plan and balance of the loan amount at the issue date`() {
        // Prepare
        val expected = AccountFormResult.Valid(
            input = AccountInput(
                name = "Автокредит",
                type = AccountType.LOAN,
                currency = AMD,
                inBudget = false,
                archived = false,
                startBalanceMinor = -300_000_000,
                startDate = LocalDate(2024, 10, 20),
                loanTerms = LoanTerms(FixedDecimal.parse("14"), LocalDate(2024, 10, 20), 60, PeriodUnit.MONTH, false, null, null),
            ),
            loanPlan = LoanPlan(300_000_000, LoanPaymentKind.ANNUITY, 6_430_000),
        )

        // Do
        val actual = loanForm.validate()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN loan already has a start balance EXPECT it kept`() {
        // Prepare
        val expected = -185_000_000L

        // Do
        val actual = (loanForm.copy(startBalance = "-1 850 000").validate() as AccountFormResult.Valid).input.startBalanceMinor

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN loan amount is zero EXPECT loan amount error`() {
        // Prepare
        val expected = AccountFormResult.Invalid(listOf(AccountFormError.BadLoanAmount))

        // Do
        val actual = loanForm.copy(loanAmount = "0").validate()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN loan term is over fifty years EXPECT term error`() {
        // Prepare
        val expected = AccountFormResult.Invalid(listOf(AccountFormError.BadTerm))

        // Do
        val actual = loanForm.copy(termMonths = "601").validate()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN manual payment is not a number EXPECT payment error`() {
        // Prepare
        val expected = AccountFormResult.Invalid(listOf(AccountFormError.BadPayment))

        // Do
        val actual = loanForm.copy(manualPayment = "abc").validate()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN manual payment is below the monthly interest EXPECT payment below interest error`() {
        // Prepare
        val expected = AccountFormResult.Invalid(listOf(AccountFormError.PaymentBelowInterest))

        // Do
        val actual = loanForm.copy(manualPayment = "10 000").validate()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN loan form is empty EXPECT loan without terms and plan`() {
        // Prepare
        val form = loanForm.copy(loanAmount = "", rate = "", termMonths = "", manualPayment = "")
        val expected = AccountFormResult.Valid(input = loanInput.copy(startBalanceMinor = 0, startDate = today, loanTerms = null))

        // Do
        val actual = form.validate()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN loan data is enough EXPECT payment hint with the manual payment`() {
        // Prepare
        val expected = "По этим данным построим график: платёж 64\u2006\u2060300\u00A0֏. Не совпадает с банком — поправьте платёж вручную."

        // Do
        val actual = loanForm.paymentHint(today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN loan data is not enough EXPECT no payment hint`() {
        // Prepare
        val form = loanForm.copy(termMonths = "")

        // Do
        val actual = form.paymentHint(today)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN deposit with goal becomes a form and is validated EXPECT the same terms and goal`() {
        // Prepare
        val terms = LoanTerms(FixedDecimal.parse("9"), LocalDate(2025, 6, 15), 24, PeriodUnit.MONTH, true, 1, PeriodUnit.MONTH)
        val goal = AccountGoal(300_000_000, LocalDate(2027, 6, 15))
        val account = cashAmd.copy(type = AccountType.DEPOSIT, inBudget = false, startDate = LocalDate(2025, 6, 15), loanTerms = terms, goal = goal)
        val expected = AccountFormResult.Valid(input = account.toInput(), goal = goal)

        // Do
        val actual = AccountForm.of(account).validate()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN loan with plan becomes a form and is validated EXPECT the same terms and plan`() {
        // Prepare
        val terms = LoanTerms(FixedDecimal.parse("14"), LocalDate(2024, 10, 20), 60, PeriodUnit.MONTH, false, null, null)
        val plan = LoanPlan(300_000_000, LoanPaymentKind.DIFFERENTIATED, null)
        val account = cashAmd.copy(
            type = AccountType.LOAN,
            inBudget = false,
            startDate = LocalDate(2026, 11, 21),
            startBalance = cashAmd.startBalance.copy(amountMinor = -185_000_000),
            loanTerms = terms,
            loanPlan = plan,
        )
        val expected = AccountFormResult.Valid(input = account.toInput(), loanPlan = plan)

        // Do
        val actual = AccountForm.of(account).validate()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN imported loan in days is saved with a new name EXPECT terms kept and no plan`() {
        // Prepare
        val account = cashAmd.copy(type = AccountType.LOAN, inBudget = false, loanTerms = importedLoanTerms, loanPlan = null)
        val expected = AccountFormResult.Valid(input = account.toInput().copy(name = "Кредит 2"), loanPlan = null)

        // Do
        val actual = AccountForm.of(account).copy(name = "Кредит 2").validate()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN imported loan in days gets a new rate EXPECT term in days kept`() {
        // Prepare
        val account = cashAmd.copy(
            type = AccountType.LOAN,
            inBudget = false,
            startBalance = cashAmd.startBalance.copy(amountMinor = -185_000_000),
            loanTerms = importedLoanTerms,
            loanPlan = null,
        )
        val expected = importedLoanTerms.copy(interestRatePercent = FixedDecimal.parse("15"))

        // Do
        val actual = (AccountForm.of(account).copy(rate = "15").validate() as AccountFormResult.Valid).input.loanTerms

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit with weekly payoff is saved with a new name EXPECT terms kept`() {
        // Prepare
        val account = cashAmd.copy(type = AccountType.DEPOSIT, inBudget = false, loanTerms = weeklyDepositTerms)
        val expected = weeklyDepositTerms

        // Do
        val actual = (AccountForm.of(account).copy(name = "Вклад 2").validate() as AccountFormResult.Valid).input.loanTerms

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit with payoff at the end is saved with a new name EXPECT capitalization flag unchanged`() {
        // Prepare
        val terms = LoanTerms(FixedDecimal.parse("9"), LocalDate(2025, 6, 15), 12, PeriodUnit.MONTH, true, null, null)
        val account = cashAmd.copy(type = AccountType.DEPOSIT, inBudget = false, loanTerms = terms)
        val expected = true

        // Do
        val actual = (AccountForm.of(account).copy(name = "Вклад 2", rate = "9,5").validate() as AccountFormResult.Valid).input.loanTerms!!.capitalization

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit becomes a loan EXPECT deposit terms not carried and empty term error`() {
        // Prepare
        val account = cashAmd.copy(type = AccountType.DEPOSIT, inBudget = false, loanTerms = weeklyDepositTerms)
        val form = AccountForm.of(account).copy(type = AccountType.LOAN, loanAmount = "3 000 000", rate = "14", termMonths = "")
        val expected = AccountFormResult.Invalid(listOf(AccountFormError.BadTerm))

        // Do
        val actual = form.validate()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN new account is a card EXPECT in budget`() {
        // Prepare
        val form = AccountForm.blank(AMD, today)

        // Do
        val actual = form.budgetOn()

        // Check
        assertEquals(true, actual)
    }

    @Test
    fun `WHEN new account is a deposit EXPECT off budget`() {
        // Prepare
        val form = AccountForm.blank(AMD, today).copy(type = AccountType.DEPOSIT)

        // Do
        val actual = form.budgetOn()

        // Check
        assertEquals(false, actual)
    }

    @Test
    fun `WHEN new account is a loan EXPECT off budget`() {
        // Prepare
        val form = AccountForm.blank(AMD, today).copy(type = AccountType.LOAN)

        // Do
        val actual = form.budgetOn()

        // Check
        assertEquals(false, actual)
    }

    @Test
    fun `WHEN deposit switched into budget and type changed to loan EXPECT manual choice kept`() {
        // Prepare
        val form = AccountForm.blank(AMD, today).copy(type = AccountType.DEPOSIT, inBudget = true)

        // Do
        val actual = form.copy(type = AccountType.LOAN).budgetOn()

        // Check
        assertEquals(true, actual)
    }

    @Test
    fun `WHEN new deposit validated without touching the switch EXPECT input off budget`() {
        // Prepare
        val form = AccountForm.blank(AMD, today).copy(name = "Вклад", type = AccountType.DEPOSIT, startBalance = "1000")

        // Do
        val actual = (form.validate() as AccountFormResult.Valid).input.inBudget

        // Check
        assertEquals(false, actual)
    }
}
