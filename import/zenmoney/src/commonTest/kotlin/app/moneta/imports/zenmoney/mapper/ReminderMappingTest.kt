package app.moneta.imports.zenmoney.mapper

import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.imports.zenmoney.dto.ZenAccount
import app.moneta.imports.zenmoney.dto.ZenAmount
import app.moneta.imports.zenmoney.dto.ZenInstrument
import app.moneta.imports.zenmoney.dto.ZenReminder
import app.moneta.imports.zenmoney.dto.ZenReminderMarker
import app.moneta.imports.zenmoney.dto.ZenUser
import app.moneta.imports.zenmoney.dto.ZenmoneyDiff
import app.moneta.imports.zenmoney.model.EntityKind
import app.moneta.imports.zenmoney.model.ImportWarning
import app.moneta.imports.zenmoney.model.ImportWarningKind
import app.moneta.imports.zenmoney.model.MappedDetails
import app.moneta.imports.zenmoney.model.MappedRecurring
import app.moneta.imports.zenmoney.model.MappedSkip
import app.moneta.imports.zenmoney.model.RecurringCandidate
import app.moneta.imports.zenmoney.model.SkipReason
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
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

    @Test
    fun `WHEN day step 7 points 0 and 3 EXPECT week rule with two weekdays`() {
        // Prepare
        val reminder = monthlyReminder.copy(interval = "day", step = 7, points = listOf(0, 3), startDate = "2026-01-05", endDate = null)
        val diff = baseDiff.copy(reminder = listOf(reminder))
        val expected = RecurrenceRule(
            LocalDate(2026, 1, 5), null, PeriodUnit.WEEK, 1, setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY),
        )

        // Do
        val actual = mapper.map(diff, setOf("rem-monthly"), today).recurring.single().rule

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month points nonzero EXPECT warning and rule by start date`() {
        // Prepare
        val diff = baseDiff.copy(reminder = listOf(monthlyReminder.copy(points = listOf(2))))
        val expected = Pair(ImportWarning(ImportWarningKind.REMINDER_POINTS_IGNORED, 1), RecurrenceRule(LocalDate(2024, 1, 31), LocalDate(2025, 1, 31), PeriodUnit.MONTH, 1))

        // Do
        val result = mapper.map(diff, setOf("rem-monthly"), today)
        val actual = Pair(result.warnings.single(), result.recurring.single().rule)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN processed markers EXPECT trackFrom day after last`() {
        // Prepare
        val markers = listOf(
            ZenReminderMarker("m1", "rem-monthly", "processed", "2024-03-01"),
            ZenReminderMarker("m2", "rem-monthly", "deleted", "2024-04-30"),
            ZenReminderMarker("m3", "rem-monthly", "planned", "2024-08-31"),
        )
        val diff = baseDiff.copy(reminder = listOf(monthlyReminder), reminderMarker = markers)
        val expected = LocalDate(2024, 5, 1)

        // Do
        val actual = mapper.map(diff, setOf("rem-monthly"), today).recurring.single().trackFrom

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN marker is before rule date EXPECT that occurrence still expected`() {
        // Prepare
        val reminder = monthlyReminder.copy(startDate = "2024-09-01", endDate = null)
        val markers = listOf(ZenReminderMarker("m1", "rem-monthly", "processed", "2024-08-31"))
        val diff = baseDiff.copy(reminder = listOf(reminder), reminderMarker = markers)

        // Do
        val actual = mapper.map(diff, setOf("rem-monthly"), today).recurring.single().trackFrom

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN only planned markers EXPECT trackFrom null`() {
        // Prepare
        val markers = listOf(ZenReminderMarker("m1", "rem-monthly", "planned", "2024-03-01"))
        val diff = baseDiff.copy(reminder = listOf(monthlyReminder), reminderMarker = markers)

        // Do
        val actual = mapper.map(diff, setOf("rem-monthly"), today).recurring.single().trackFrom

        // Check
        assertNull(actual)
    }
}
