package app.moneta.core.model.recurring

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.operation.OperationDetails
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val author = AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa"))
private val details = OperationDetails.Expense(AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011")), 100, null, null)
private val created = Instant.fromEpochMilliseconds(1_700_000_000_000)
private val createdLater = Instant.fromEpochMilliseconds(1_700_000_100_000)
private val dec1 = LocalDate(2026, 12, 1)

private val dailyFromNov28 = RecurringOperation(
    id = RecurringOperationId(Uuid.parse("00000000-0000-0000-0000-000000000071")),
    details = details,
    comment = null,
    rule = RecurrenceRule(LocalDate(2026, 11, 28), null, PeriodUnit.DAY, 1),
    externalRef = null,
    meta = RecordMeta(created, created, null, author),
)
private val monthlyOnFirst = dailyFromNov28.copy(
    id = RecurringOperationId(Uuid.parse("00000000-0000-0000-0000-000000000072")),
    rule = RecurrenceRule(LocalDate(2026, 12, 1), null, PeriodUnit.MONTH, 1),
    meta = RecordMeta(createdLater, createdLater, null, author),
)
private val finishedRule = dailyFromNov28.copy(
    id = RecurringOperationId(Uuid.parse("00000000-0000-0000-0000-000000000073")),
    rule = RecurrenceRule(LocalDate(2026, 10, 1), null, PeriodUnit.MONTH, 1, count = 2),
)

class RecurringPlanTest {

    @Test
    fun `WHEN occurrences handled EXPECT they are not awaited`() {
        // Prepare
        val handled = setOf(OccurrenceKey(dailyFromNov28.id, LocalDate(2026, 11, 29)))
        val expected = listOf(LocalDate(2026, 11, 28), LocalDate(2026, 11, 30), dec1)

        // Do
        val actual = RecurringPlan.expected(listOf(dailyFromNov28), handled, dec1).map { it.date }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN track from is after start EXPECT earlier dates are not awaited`() {
        // Prepare
        val rule = dailyFromNov28.copy(trackFrom = LocalDate(2026, 11, 30))
        val expected = listOf(LocalDate(2026, 11, 30), dec1)

        // Do
        val actual = RecurringPlan.expected(listOf(rule), emptySet(), dec1).map { it.date }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule is deleted EXPECT no dates`() {
        // Prepare
        val deleted = dailyFromNov28.copy(meta = RecordMeta(created, created, created, author))
        val expected = emptyList<PlannedOccurrence>()

        // Do
        val actual = RecurringPlan.expected(listOf(deleted), emptySet(), dec1)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN several dates are overdue EXPECT each one is awaited separately`() {
        // Prepare
        val expected = 3

        // Do
        val actual = RecurringPlan.expected(listOf(dailyFromNov28), emptySet(), dec1).count { it.isOverdue(dec1) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two rules fall on one day EXPECT older rule first`() {
        // Prepare
        val expected = listOf(dailyFromNov28.id, monthlyOnFirst.id)

        // Do
        val actual = RecurringPlan.expected(listOf(monthlyOnFirst, dailyFromNov28), emptySet(), dec1)
            .filter { it.date == dec1 }
            .map { it.rule.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN today is first of December EXPECT feed horizon at end of December`() {
        // Prepare
        val expected = LocalDate(2026, 12, 31)

        // Do
        val actual = RecurringPlan.feedHorizon(dec1)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN week after today reaches next month EXPECT feed horizon at end of that month`() {
        // Prepare
        val expected = LocalDate(2027, 1, 31)

        // Do
        val actual = RecurringPlan.feedHorizon(LocalDate(2026, 12, 26))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN oldest date is handled EXPECT next due is the following one`() {
        // Prepare
        val handled = setOf(OccurrenceKey(dailyFromNov28.id, LocalDate(2026, 11, 28)))
        val expected = LocalDate(2026, 11, 29)

        // Do
        val actual = RecurringPlan.nextDue(dailyFromNov28, handled, dec1)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN all dates of finished rule are handled EXPECT no next due`() {
        // Prepare
        val handled = setOf(
            OccurrenceKey(finishedRule.id, LocalDate(2026, 10, 1)),
            OccurrenceKey(finishedRule.id, LocalDate(2026, 11, 1)),
        )

        // Do
        val actual = RecurringPlan.nextDue(finishedRule, handled, dec1)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN no dates left and nothing overdue EXPECT rule finished`() {
        // Prepare
        val handled = setOf(
            OccurrenceKey(finishedRule.id, LocalDate(2026, 10, 1)),
            OccurrenceKey(finishedRule.id, LocalDate(2026, 11, 1)),
        )

        // Do
        val actual = RecurringPlan.isFinished(finishedRule, handled, dec1)

        // Check
        assertTrue(actual)
    }

    @Test
    fun `WHEN an overdue occurrence is awaited EXPECT rule not finished`() {
        // Prepare
        val handled = setOf(OccurrenceKey(finishedRule.id, LocalDate(2026, 10, 1)))

        // Do
        val actual = RecurringPlan.isFinished(finishedRule, handled, dec1)

        // Check
        assertFalse(actual)
    }

    @Test
    fun `WHEN rule is endless EXPECT rule not finished`() {
        // Prepare
        val handled = emptySet<OccurrenceKey>()

        // Do
        val actual = RecurringPlan.isFinished(monthlyOnFirst, handled, dec1)

        // Check
        assertFalse(actual)
    }
}
