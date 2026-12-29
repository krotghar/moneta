package app.moneta.feature.operations.entry.logic

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.recurring.OneTimePlan
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val today = LocalDate(2026, 12, 8)
private val yesterday = LocalDate(2026, 12, 7)
private val tomorrow = LocalDate(2026, 12, 9)
private val nextWeek = LocalDate(2026, 12, 15)
private val meta = RecordMeta(
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    null,
    AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa")),
)
private val monthlyRule = RecurringOperation(
    RecurringOperationId(Uuid.parse("00000000-0000-0000-0000-000000000099")),
    OperationDetails.Expense(AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011")), 1_200_000, null, null),
    null,
    RecurrenceRule(LocalDate(2026, 10, 28), null, PeriodUnit.MONTH, 1),
    null,
    meta,
)
private val oneTimeRule = monthlyRule.copy(rule = OneTimePlan.rule(tomorrow))

class SaveWayTest {

    @Test
    fun `WHEN new operations are saved today and in the future EXPECT create then plan`() {
        // Prepare
        val expected = listOf(SaveWay.Create, SaveWay.Plan)

        // Do
        val actual = listOf(today, tomorrow).map { SaveWay.of(it, today, editing = false, posting = null) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edited operation is saved today and in the future EXPECT update then replan`() {
        // Prepare
        val expected = listOf(SaveWay.Update, SaveWay.Replan)

        // Do
        val actual = listOf(today, tomorrow).map { SaveWay.of(it, today, editing = true, posting = null) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation posted from a rule is moved after today EXPECT refusal, but not when it is there already`() {
        // Prepare
        val expected = listOf(SaveWay.FutureMoveRefused, SaveWay.Update, SaveWay.Update)

        // Do
        val actual = listOf(
            SaveWay.of(tomorrow, today, editing = true, posting = null, postedOn = today),
            SaveWay.of(tomorrow, today, editing = true, posting = null, postedOn = tomorrow),
            SaveWay.of(today, today, editing = true, posting = null, postedOn = tomorrow),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rules are posted today and in the future EXPECT post, reschedule of one-time and refusal of repeating`() {
        // Prepare
        val expected = listOf(SaveWay.Post, SaveWay.Post, SaveWay.Reschedule, SaveWay.FuturePostRefused)

        // Do
        val actual = listOf(
            SaveWay.of(today, today, editing = false, posting = oneTimeRule),
            SaveWay.of(today, today, editing = false, posting = monthlyRule),
            SaveWay.of(nextWeek, today, editing = false, posting = oneTimeRule),
            SaveWay.of(nextWeek, today, editing = false, posting = monthlyRule),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one-time rule is posted EXPECT its day but not later than today`() {
        // Prepare
        val expected = listOf(yesterday, today)

        // Do
        val actual = listOf(yesterday, tomorrow).map { postDate(oneTimeRule, it, today) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN repeating rule is posted for a past occurrence EXPECT today`() {
        // Prepare
        val expected = today

        // Do
        val actual = postDate(monthlyRule, yesterday, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one-time rule is opened with edit EXPECT its planned date`() {
        // Prepare
        val expected = tomorrow

        // Do
        val actual = postDate(oneTimeRule, tomorrow, today, editPlanned = true)

        // Check
        assertEquals(expected, actual)
    }
}
