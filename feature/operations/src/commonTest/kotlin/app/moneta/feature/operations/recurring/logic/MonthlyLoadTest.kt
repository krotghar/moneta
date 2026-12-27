package app.moneta.feature.operations.recurring.logic

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val meta = RecordMeta(
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    null,
    AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa")),
)
private val today = LocalDate(2026, 12, 1)
private val start = LocalDate(2026, 12, 7)

private val amdId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))
private val usdId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000012"))
private val refs = RecurringRefs(
    listOf(
        Account(amdId, "Карта", AccountType.CARD, AMD, true, false, Money(0, AMD), today, null, null, meta),
        Account(usdId, "Долларовый", AccountType.CARD, USD, true, false, Money(0, USD), today, null, null, meta),
    ),
    emptyList(),
    emptyList(),
)

private fun rule(number: Int, details: OperationDetails, schedule: RecurrenceRule) =
    RecurringOperation(RecurringOperationId(Uuid.parse("00000000-0000-0000-0000-0000000000$number")), details, null, schedule, null, meta)

private val monthlySchedule = RecurrenceRule(start, null, PeriodUnit.MONTH, 1)
private val expense = OperationDetails.Expense(amdId, 10_000_000, null, null)
private val usdExpense = OperationDetails.Expense(usdId, 10_000, null, null)

private val everyTenDays = rule(71, expense, RecurrenceRule(start, null, PeriodUnit.DAY, 10))
private val twiceAWeekEveryOther = rule(
    72,
    expense,
    RecurrenceRule(start, null, PeriodUnit.WEEK, 2, weekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY)),
)
private val everyOtherMonth = rule(73, expense, RecurrenceRule(start, null, PeriodUnit.MONTH, 2))
private val yearly = rule(74, expense, RecurrenceRule(start, null, PeriodUnit.YEAR, 1))
private val dollars = rule(75, usdExpense, monthlySchedule)
private val income = rule(76, OperationDetails.Income(amdId, 90_000_000, null, null), monthlySchedule)
private val transfer = rule(77, OperationDetails.Transfer(amdId, 5_000_000, usdId, 1_000, null), monthlySchedule)
private val finished = rule(78, expense, RecurrenceRule(LocalDate(2026, 10, 1), LocalDate(2026, 10, 1), PeriodUnit.MONTH, 1))
private val finishedHandled = setOf(app.moneta.core.model.recurring.OccurrenceKey(finished.id, LocalDate(2026, 10, 1)))

private fun load(vararg rules: RecurringOperation, toMain: (Money) -> Money? = { null }) =
    MonthlyLoad.of(rules.toList(), finishedHandled, refs, today, AMD, toMain)

class MonthlyLoadTest {

    @Test
    fun `WHEN a rule repeats by days EXPECT its month share rounded to a thousand`() {
        // Prepare
        // 100 000 × 30.4375 / 10 = 304 375
        val expected = MonthlyLoad(Money(30_400_000, AMD), skipped = false)

        // Do
        val actual = load(everyTenDays)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a rule repeats on two weekdays of every other week EXPECT both days counted`() {
        // Prepare
        // 100 000 × 4.348 × 2 / 2 = 434 821
        val expected = MonthlyLoad(Money(43_500_000, AMD), skipped = false)

        // Do
        val actual = load(twiceAWeekEveryOther)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rules repeat by months and years EXPECT divided by the step and by twelve`() {
        // Prepare
        // 50 000 + 8 333
        val expected = MonthlyLoad(Money(5_800_000, AMD), skipped = false)

        // Do
        val actual = load(everyOtherMonth, yearly)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN incomes transfers and finished rules are among them EXPECT only expenses counted`() {
        // Prepare
        val expected = MonthlyLoad(Money(5_000_000, AMD), skipped = false)

        // Do
        val actual = load(everyOtherMonth, income, transfer, finished)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another currency has a rate EXPECT converted to the main one`() {
        // Prepare
        val expected = MonthlyLoad(Money(3_900_000, AMD), skipped = false)

        // Do
        val actual = load(dollars) { Money(it.amountMinor * 390, AMD) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another currency has no rate EXPECT left out and reported`() {
        // Prepare
        val expected = MonthlyLoad(Money(5_000_000, AMD), skipped = true)

        // Do
        val actual = load(everyOtherMonth, dollars)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there are no expense rules EXPECT no total`() {
        // Prepare
        val expected = MonthlyLoad(null, skipped = false)

        // Do
        val actual = load(income, transfer)

        // Check
        assertEquals(expected, actual)
    }
}
