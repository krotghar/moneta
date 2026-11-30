package app.moneytracker.imports.zenmoney.mapper

import app.moneytracker.core.model.common.PeriodUnit
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.OperationKind
import app.moneytracker.core.model.recurring.RecurrenceRule
import app.moneytracker.imports.zenmoney.dto.ZenAccount
import app.moneytracker.imports.zenmoney.dto.ZenAmount
import app.moneytracker.imports.zenmoney.dto.ZenInstrument
import app.moneytracker.imports.zenmoney.dto.ZenReminder
import app.moneytracker.imports.zenmoney.dto.ZenUser
import app.moneytracker.imports.zenmoney.dto.ZenmoneyDiff
import app.moneytracker.imports.zenmoney.model.EntityKind
import app.moneytracker.imports.zenmoney.model.MappedDetails
import app.moneytracker.imports.zenmoney.model.MappedRecurring
import app.moneytracker.imports.zenmoney.model.MappedSkip
import app.moneytracker.imports.zenmoney.model.RecurringCandidate
import app.moneytracker.imports.zenmoney.model.SkipReason
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

private val RUB = CurrencyCode("RUB")
private val today = LocalDate(2026, 1, 15)
private val mapper = DefaultZenmoneyMapper()

private val baseDiff = ZenmoneyDiff(
    instrument = listOf(ZenInstrument(1, "RUB")),
    user = listOf(ZenUser(id = 10, parent = null, currency = 1)),
    account = listOf(ZenAccount(id = "acc", title = "Wallet", type = "cash", instrument = 1, inBalance = true)),
)

private val monthlyReminder = ZenReminder(
    id = "rem-monthly",
    interval = "month",
    step = 1,
    points = listOf(0),
    startDate = "2024-01-31",
    endDate = "2025-01-31",
    income = ZenAmount("0"),
    outcome = ZenAmount("99.9"),
    incomeAccount = "acc",
    outcomeAccount = "acc",
    incomeInstrument = 1,
    outcomeInstrument = 1,
    comment = "subscription",
    changed = 700,
)

private val oneTimeReminder = monthlyReminder.copy(id = "rem-once", interval = null, step = 0)

private val expectedCandidate = RecurringCandidate(
    zenId = "rem-monthly",
    kind = OperationKind.EXPENSE,
    amount = Money(9990, RUB),
    accountName = "Wallet",
    categoryName = null,
    payeeName = null,
    unit = PeriodUnit.MONTH,
    step = 1,
    startDate = LocalDate(2024, 1, 31),
    alreadyImported = false,
)

private val expectedRecurring = MappedRecurring(
    zenId = "rem-monthly",
    details = MappedDetails.Expense("acc", 9990, null, null),
    comment = "subscription",
    rule = RecurrenceRule(LocalDate(2024, 1, 31), LocalDate(2025, 1, 31), PeriodUnit.MONTH, 1),
    zenChanged = Instant.fromEpochSeconds(700),
)

class ReminderMappingTest {

    @Test
    fun `WHEN reminder repeats monthly EXPECT it is a candidate`() {
        // Prepare
        val diff = baseDiff.copy(reminder = listOf(monthlyReminder))
        val expected = listOf(expectedCandidate)

        // Do
        val actual = mapper.recurringCandidates(diff)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reminder is one time EXPECT it is not a candidate`() {
        // Prepare
        val diff = baseDiff.copy(reminder = listOf(oneTimeReminder, monthlyReminder))
        val expected = listOf("rem-monthly")

        // Do
        val actual = mapper.recurringCandidates(diff).map { it.zenId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reminder is one time EXPECT skipped as one time even if selected`() {
        // Prepare
        val diff = baseDiff.copy(reminder = listOf(oneTimeReminder))
        val expected = listOf(MappedSkip(EntityKind.RECURRING, SkipReason.REMINDER_ONE_TIME))

        // Do
        val actual = mapper.map(diff, setOf("rem-once"), today).skips

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN repeating reminder is selected EXPECT recurring operation with rule`() {
        // Prepare
        val diff = baseDiff.copy(reminder = listOf(monthlyReminder))
        val expected = listOf(expectedRecurring)

        // Do
        val actual = mapper.map(diff, setOf("rem-monthly"), today).recurring

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN repeating reminder is not selected EXPECT skipped as not selected`() {
        // Prepare
        val diff = baseDiff.copy(reminder = listOf(monthlyReminder))
        val expected = Pair(emptyList<MappedRecurring>(), listOf(MappedSkip(EntityKind.RECURRING, SkipReason.REMINDER_NOT_SELECTED)))

        // Do
        val result = mapper.map(diff, emptySet(), today)
        val actual = Pair(result.recurring, result.skips)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reminder interval is weekly with step EXPECT week unit and step`() {
        // Prepare
        val diff = baseDiff.copy(reminder = listOf(monthlyReminder.copy(interval = "week", step = 2)))
        val expected = RecurrenceRule(LocalDate(2024, 1, 31), LocalDate(2025, 1, 31), PeriodUnit.WEEK, 2)

        // Do
        val actual = mapper.map(diff, setOf("rem-monthly"), today).recurring.single().rule

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN selected reminder has unknown interval EXPECT skipped as unsupported and not a candidate`() {
        // Prepare
        val diff = baseDiff.copy(reminder = listOf(monthlyReminder.copy(interval = "decade")))
        val expected = Pair(emptyList<RecurringCandidate>(), listOf(MappedSkip(EntityKind.RECURRING, SkipReason.UNSUPPORTED_SHAPE)))

        // Do
        val actual = Pair(mapper.recurringCandidates(diff), mapper.map(diff, setOf("rem-monthly"), today).skips)

        // Check
        assertEquals(expected, actual)
    }
}
