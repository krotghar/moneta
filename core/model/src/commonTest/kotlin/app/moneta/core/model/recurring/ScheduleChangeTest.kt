package app.moneta.core.model.recurring

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.operation.OperationDetails
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val today = LocalDate(2026, 11, 30)
private val tomorrow = LocalDate(2026, 12, 1)
private val october = LocalDate(2026, 10, 28)
private val november = LocalDate(2026, 11, 28)
private val monthly = RecurrenceRule(october, null, PeriodUnit.MONTH, 1)
private val rent = RecurringOperation(
    RecurringOperationId(Uuid.parse("00000000-0000-0000-0000-000000000071")),
    OperationDetails.Expense(AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011")), 1_200_000, null, null),
    null, monthly, null, RecordMeta(Instant.DISTANT_PAST, Instant.DISTANT_PAST, null, AuthorId(Uuid.NIL)),
)

class ScheduleChangeTest {

    @Test
    fun `WHEN the schedule changes EXPECT the payments not posted by today kept`() {
        // Prepare
        val handled = setOf(OccurrenceKey(rent.id, october))
        val expected = listOf(november)

        // Do
        val new = monthly.copy(monthDay = 5)
        val actual = ScheduleChange.waiting(rent, new, handled, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only the ending changes EXPECT nothing kept`() {
        // Prepare
        val new = monthly.copy(endDate = today)
        val expected = emptyList<LocalDate>() to null

        // Do
        val kept = ScheduleChange.waiting(rent, new, emptySet(), today)
        val actual = kept to ScheduleChange.trackFrom(rent, new, emptySet(), today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN any part of the schedule changes EXPECT tomorrow as its first day`() {
        // Prepare
        val weekly = rent.copy(rule = RecurrenceRule(november, null, PeriodUnit.WEEK, 1))
        val changes = listOf(rent to monthly.copy(step = 2), rent to monthly.copy(monthDay = 5), rent to monthly.copy(startDate = november, monthDay = 28), rent to monthly.copy(unit = PeriodUnit.YEAR), weekly to weekly.rule.copy(weekdays = setOf(kotlinx.datetime.DayOfWeek.MONDAY)))
        val expected = List(5) { tomorrow }

        // Do
        val days = changes.map { (old, new) -> ScheduleChange.trackFrom(old, new, emptySet(), today) }
        val actual = days

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the rule tracks from a later day EXPECT that day`() {
        // Prepare
        val tracking = rent.copy(trackFrom = LocalDate(2026, 12, 20))
        val expected = LocalDate(2026, 12, 20)

        // Do
        val new = monthly.copy(monthDay = 5)
        val actual = ScheduleChange.trackFrom(tracking, new, emptySet(), today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing of the rule could wait yet EXPECT its new schedule from its start but not before today`() {
        // Prepare
        val ahead = rent.copy(rule = monthly.copy(startDate = LocalDate(2027, 1, 5)))
        val expected = listOf(null, today)

        // Do
        val actual = listOf(today, october).map { ScheduleChange.trackFrom(ahead, monthly.copy(startDate = it), emptySet(), today) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a payment was posted ahead of the start EXPECT the new schedule from tomorrow`() {
        // Prepare
        val start = LocalDate(2027, 1, 5)
        val ahead = rent.copy(rule = monthly.copy(startDate = start))
        val expected = tomorrow

        // Do
        val actual = ScheduleChange.trackFrom(ahead, monthly.copy(startDate = today), setOf(OccurrenceKey(rent.id, start)), today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the schedule changed on an earlier day and has had no date since EXPECT tomorrow`() {
        // Prepare
        val moved = rent.copy(rule = monthly.copy(startDate = november, monthDay = 5), trackFrom = LocalDate(2026, 11, 29))
        val expected = tomorrow

        // Do
        val actual = ScheduleChange.trackFrom(moved, moved.rule.copy(monthDay = 30), emptySet(), today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the first date of the rule is today EXPECT tomorrow as the first day of its new schedule`() {
        // Prepare
        val begun = rent.copy(rule = monthly.copy(startDate = today))
        val expected = tomorrow

        // Do
        val actual = ScheduleChange.trackFrom(begun, monthly.copy(startDate = today, monthDay = 5), emptySet(), today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the start goes ahead and back to today EXPECT the payment kept today not awaited by the rule too`() {
        // Prepare
        val begun = rent.copy(rule = monthly.copy(startDate = today))
        val ahead = monthly.copy(startDate = LocalDate(2027, 1, 5))
        val moved = begun.copy(rule = ahead, trackFrom = ScheduleChange.trackFrom(begun, ahead, emptySet(), today))
        val expected = tomorrow

        // Do
        val actual = ScheduleChange.trackFrom(moved, begun.rule, emptySet(), today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the id of a kept payment is taken twice EXPECT the rule back and other dates apart`() {
        // Prepare
        val id = rent.id
        val expected = Triple(id, true, true)

        // Do
        val kept = ScheduleChange.keptId(id, november)
        val actual = Triple(ScheduleChange.keptId(kept, november), kept != id, kept != ScheduleChange.keptId(id, october))

        // Check
        assertEquals(expected, actual)
    }
}
