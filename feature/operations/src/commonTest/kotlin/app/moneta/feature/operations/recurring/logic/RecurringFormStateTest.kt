package app.moneta.feature.operations.recurring.logic

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.LoanTerms
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.toInput
import app.moneta.feature.operations.entry.logic.AmountExpression
import app.moneta.feature.operations.entry.logic.EntryError
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val meta = RecordMeta(
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    null,
    AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa")),
)
private val today = LocalDate(2026, 12, 1)
private val tomorrow = LocalDate(2026, 12, 2)
private val december10 = LocalDate(2026, 12, 10)

private val cardId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))
private val cashId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000012"))
private val card = Account(cardId, "Карта", AccountType.CARD, AMD, true, false, Money(0, AMD), today, null, null, meta)
private val cash = Account(cashId, "Наличные", AccountType.CASH, AMD, true, false, Money(0, AMD), today, null, null, meta)
private val accounts = listOf(card, cash)

private val loanId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000013"))
private val loanTerms = LoanTerms(FixedDecimal.parse("12"), LocalDate(2026, 11, 20), 12, PeriodUnit.MONTH, false, null, null)
private val loan = Account(loanId, "Автокредит", AccountType.LOAN, AMD, false, false, Money(-120_000_000, AMD), LocalDate(2026, 11, 20), loanTerms, null, meta)
private val loanInUsd = loan.copy(currency = CurrencyCode("USD"))
private val loanPaymentDate = LocalDate(2026, 12, 20)

private val twelveThousand = AmountExpression.ofMinor(1_200_000, 2)
private val expenseDetails = OperationDetails.Expense(cardId, 1_200_000, null, null)

private val newForm = RecurringFormState.new(today, cardId).copy(amount = twelveThousand)
private val formFromDecember10 = newForm.withStartDate(december10)

private val existing = RecurringOperation(
    id = RecurringOperationId(Uuid.parse("00000000-0000-0000-0000-000000000071")),
    details = expenseDetails,
    comment = null,
    rule = RecurrenceRule(december10, null, PeriodUnit.MONTH, 1, monthDay = 10),
    externalRef = null,
    meta = meta,
    trackFrom = LocalDate(2026, 11, 30),
)

private fun valid(result: RuleResult): RecurringOperationInput = (result as RuleResult.Valid).input

class RecurringFormStateTest {

    @Test
    fun `WHEN calendar month off EXPECT DAY rule with step 30`() {
        // Prepare
        val expected = RecurrenceRule(today, null, PeriodUnit.DAY, 30)

        // Do
        val actual = valid(newForm.withCalendarMonth(false).toInput(accounts, null, false, today)).rule

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN DAY rule opened EXPECT day interval with its step`() {
        // Prepare
        val dayRule = existing.copy(rule = RecurrenceRule(december10, null, PeriodUnit.DAY, 5))
        val expected = PeriodUnit.DAY to 5

        // Do
        val form = RecurringFormState.fromRule(dayRule, accounts)
        val actual = form.interval to form.shownStep

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN last day chip EXPECT month day 31`() {
        // Prepare
        val expected = 31

        // Do
        val actual = valid(newForm.withMonthDay(31).toInput(accounts, null, false, today)).rule.monthDay

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN last weekday unchecked EXPECT it stays checked`() {
        // Prepare
        val expected = setOf(DayOfWeek.TUESDAY)

        // Do
        val actual = newForm.withInterval(PeriodUnit.WEEK).withWeekdayToggled(DayOfWeek.TUESDAY).weekdays

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN end count set EXPECT end date null and count stored`() {
        // Prepare
        val expected = null to 12

        // Do
        val rule = valid(newForm.withEnding(RuleEnding.Count).toInput(accounts, null, false, today)).rule
        val actual = rule.endDate to rule.count

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN count decreased below two EXPECT it stops at two`() {
        // Prepare
        val expected = 2

        // Do
        val actual = (1..20).fold(newForm.withEnding(RuleEnding.Count)) { form, _ -> form.withCountChange(-1) }.count

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN end date set EXPECT count null and end date stored`() {
        // Prepare
        val expected = LocalDate(2027, 6, 1) to null

        // Do
        val rule = valid(newForm.withEnding(RuleEnding.Date).toInput(accounts, null, false, today)).rule
        val actual = rule.endDate to rule.count

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN schedule changed and rule has handled occurrences EXPECT track from tomorrow`() {
        // Prepare
        val expected = tomorrow

        // Do
        val form = RecurringFormState.fromRule(existing, accounts).withStepChange(1)
        val actual = valid(form.toInput(accounts, existing, true, today)).trackFrom

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN schedule changed and rule tracks from a past date without handled EXPECT track from tomorrow`() {
        // Prepare
        val expected = tomorrow

        // Do
        val form = RecurringFormState.fromRule(existing, accounts).withStepChange(1)
        val actual = valid(form.toInput(accounts, existing, false, today)).trackFrom

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN schedule changed and rule tracks from a later date EXPECT that date kept`() {
        // Prepare
        val later = LocalDate(2026, 12, 20)
        val tracking = existing.copy(trackFrom = later)
        val expected = later

        // Do
        val form = RecurringFormState.fromRule(tracking, accounts).withStepChange(1)
        val actual = valid(form.toInput(accounts, tracking, true, today)).trackFrom

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN schedule changed and rule has nothing handled and no track from EXPECT track from stays empty`() {
        // Prepare
        val fresh = existing.copy(trackFrom = null)
        val expected = null

        // Do
        val form = RecurringFormState.fromRule(fresh, accounts).withStepChange(1)
        val actual = valid(form.toInput(accounts, fresh, false, today)).trackFrom

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income with a payee opened and saved unchanged EXPECT the same input`() {
        // Prepare
        val incomeRule = existing.copy(
            details = OperationDetails.Income(cardId, 1_200_000, null, app.moneta.core.model.payee.PayeeId(Uuid.parse("00000000-0000-0000-0000-000000000041"))),
        )
        val expected = incomeRule.toInput()

        // Do
        val actual = valid(RecurringFormState.fromRule(incomeRule, accounts).toInput(accounts, incomeRule, true, today))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only amount changed EXPECT track from kept`() {
        // Prepare
        val expected = existing.trackFrom

        // Do
        val form = RecurringFormState.fromRule(existing, accounts).copy(amount = AmountExpression.ofMinor(1_300_000, 2))
        val actual = valid(form.toInput(accounts, existing, true, today)).trackFrom

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule opened and saved unchanged EXPECT the same input`() {
        // Prepare
        val expected = existing.toInput()

        // Do
        val actual = valid(RecurringFormState.fromRule(existing, accounts).toInput(accounts, existing, true, today))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month rule EXPECT next dates on the same day of each month`() {
        // Prepare
        val expected = "10 дек · 10 янв · 10 фев"

        // Do
        val actual = formFromDecember10.nextDates(today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month without calendar EXPECT next dates every 30 days`() {
        // Prepare
        val expected = "10 дек · 9 янв · 8 фев"

        // Do
        val actual = formFromDecember10.withCalendarMonth(false).nextDates(today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN week rule on Wednesday and Saturday EXPECT next dates with weekdays`() {
        // Prepare
        val expected = "сб 12 дек · ср 16 дек · сб 19 дек"

        // Do
        val form = formFromDecember10.withInterval(PeriodUnit.WEEK)
            .withWeekdayToggled(DayOfWeek.WEDNESDAY)
            .withWeekdayToggled(DayOfWeek.SATURDAY)
            .withWeekdayToggled(DayOfWeek.THURSDAY)
        val actual = form.nextDates(today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN year rule EXPECT next dates with the year`() {
        // Prepare
        val expected = "10 дек 2026 · 10 дек 2027"

        // Do
        val actual = formFromDecember10.withInterval(PeriodUnit.YEAR).nextDates(today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN start moved and month day followed the start EXPECT month day follows`() {
        // Prepare
        val expected = 10

        // Do
        val actual = newForm.withStartDate(december10).monthDay

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN start moved and month day was chosen by hand EXPECT month day kept`() {
        // Prepare
        val expected = 31

        // Do
        val actual = newForm.withMonthDay(31).withStartDate(december10).monthDay

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation of past month is made regular EXPECT start in the future on the same day`() {
        // Prepare
        val operation = Operation(
            id = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000081")),
            date = LocalDate(2026, 10, 20),
            details = expenseDetails,
            comment = "Интернет",
            tagIds = emptySet(),
            recurringOperationId = null,
            originalPayee = null,
            externalRef = null,
            meta = meta,
        )
        val expected = LocalDate(2026, 12, 20) to 20

        // Do
        val form = RecurringFormState.fromOperation(operation, PeriodUnit.MONTH, 1, today, accounts)
        val actual = form.startDate to form.monthDay

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount is empty EXPECT no amount error`() {
        // Prepare
        val expected = RuleResult.Invalid(EntryError.NoAmount)

        // Do
        val actual = newForm.copy(amount = AmountExpression()).toInput(accounts, null, false, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer accounts are the same EXPECT same account error`() {
        // Prepare
        val expected = RuleResult.Invalid(EntryError.SameAccount)

        // Do
        val form = newForm.copy(kind = RuleKind.Transfer, toAccountId = cardId)
        val actual = form.toInput(accounts, null, false, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN kind switched to income EXPECT payee dropped`() {
        // Prepare
        val withPayee = newForm.copy(payeeId = app.moneta.core.model.payee.PayeeId(Uuid.parse("00000000-0000-0000-0000-000000000041")))

        // Do
        val actual = withPayee.withKind(RuleKind.Income, accounts).payeeId

        // Check
        assertEquals(null, actual)
    }

    @Test
    fun `WHEN loan form built in the same currency EXPECT monthly transfer to the loan with the payment in both amounts`() {
        // Prepare
        val payment = AmountExpression.ofMinor(10_661_855, 2)
        val expected = RecurringFormState.new(loanPaymentDate, cardId).copy(
            kind = RuleKind.Transfer,
            toAccountId = loanId,
            amount = payment,
            toAmount = payment,
            comment = "Автокредит",
            monthDay = 20,
        )

        // Do
        val actual = RecurringFormState.forLoan(loan, card, 10_661_855, loanPaymentDate, 20)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN loan currency differs from the source EXPECT payment only in the credited amount`() {
        // Prepare
        val expected = RecurringFormState.new(loanPaymentDate, cardId).copy(
            kind = RuleKind.Transfer,
            toAccountId = loanId,
            amount = AmountExpression(),
            toAmount = AmountExpression.ofMinor(10_661_855, 2),
            comment = "Автокредит",
            monthDay = 20,
        )

        // Do
        val actual = RecurringFormState.forLoan(loanInUsd, card, 10_661_855, loanPaymentDate, 20)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN loan form built without a source account EXPECT payment in both amounts`() {
        // Prepare
        val payment = AmountExpression.ofMinor(10_661_855, 2)
        val expected = RecurringFormState.new(loanPaymentDate, null).copy(
            kind = RuleKind.Transfer,
            toAccountId = loanId,
            amount = payment,
            toAmount = payment,
            comment = "Автокредит",
            monthDay = 20,
        )

        // Do
        val actual = RecurringFormState.forLoan(loan, null, 10_661_855, loanPaymentDate, 20)

        // Check
        assertEquals(expected, actual)
    }
}
