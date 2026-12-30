package app.moneta.feature.reminders.ios

import app.moneta.core.designsystem.mapping.PlannedLookup
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.OneTimePlan
import app.moneta.core.model.recurring.PlannedOccurrence
import app.moneta.core.model.recurring.PlannedView
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val amd = CurrencyCode("AMD")
private val today = LocalDate(2026, 12, 30)
private val later = LocalDate(2027, 1, 2)
private val meta = RecordMeta(Instant.fromEpochSeconds(0), Instant.fromEpochSeconds(0), null, AuthorId(Uuid.random()))
private val card = Account(AccountId(Uuid.random()), "Карта", AccountType.CARD, amd, true, false, Money(0, amd), LocalDate(2026, 1, 1), null, null, meta)
private val lookup = PlannedLookup.of(listOf(card), emptyList(), emptyList())

private fun rule(date: LocalDate) =
    RecurringOperation(RecurringOperationId(Uuid.random()), OperationDetails.Expense(card.id, 500_000, null, null), null, OneTimePlan.rule(date), null, meta)

private val rent = rule(today)
private val internet = rule(later)
private val view = PlannedView(today, listOf(rent, internet), emptySet(), listOf(PlannedOccurrence(rent, today), PlannedOccurrence(internet, later)))

/** 10:00 in Yerevan is 06:00 UTC. */
private val morning = Instant.parse("2026-12-30T05:00:00Z")
private val noon = Instant.parse("2026-12-30T08:00:00Z")

class ReminderPlanTest {
    @Test
    fun `WHEN payments wait EXPECT a notification a day with what waits by then`() {
        // Do
        val actual = reminderPlanOf(view, enabled = true, lookup, morning)

        // Check
        assertEquals(ReminderPlan.DAYS, actual.reminders.size)
        assertEquals(Instant.parse("2026-12-30T06:00:00Z").epochSeconds, actual.reminders.first().at)
        assertEquals(listOf(1, 1, 1, 2, 2), actual.reminders.take(5).map { it.title.substringAfterLast(' ').toInt() })
        assertEquals(1, actual.awaiting)
        assertEquals(2, actual.promised)
    }

    @Test
    fun `WHEN the hour has passed EXPECT the first one tomorrow`() {
        // Do
        val actual = reminderPlanOf(view, enabled = true, lookup, noon).reminders.first().id

        // Check
        assertEquals("awaiting-2026-12-31", actual)
    }

    @Test
    fun `WHEN nothing waits yet EXPECT silence until the day comes`() {
        // Prepare
        val waiting = view.copy(expected = view.expected.drop(1), handled = setOf(OccurrenceKey(rent.id, today)))

        // Do
        val actual = reminderPlanOf(waiting, enabled = true, lookup, morning)

        // Check
        assertEquals("awaiting-2027-01-02", actual.reminders.first().id)
        assertEquals(0, actual.awaiting)
        assertEquals(1, actual.promised)
    }

    @Test
    fun `WHEN switched off EXPECT no notifications`() {
        // Do
        val actual = reminderPlanOf(view, enabled = false, lookup, morning).reminders

        // Check
        assertEquals(emptyList(), actual)
    }
}
