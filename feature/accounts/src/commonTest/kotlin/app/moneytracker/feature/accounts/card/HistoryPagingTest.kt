package app.moneytracker.feature.accounts.card

import app.moneytracker.core.model.common.AuthorId
import app.moneytracker.core.model.common.RecordMeta
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.feature.accounts.cashAmd
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val newestDay = LocalDate(2026, 11, 30)
private val middleDay = LocalDate(2026, 11, 29)
private val oldestDay = LocalDate(2026, 11, 28)

private val historyMeta = RecordMeta(
    Instant.fromEpochSeconds(0),
    Instant.fromEpochSeconds(0),
    null,
    AuthorId(Uuid.parse("00000000-0000-0000-0000-0000000000a1")),
)
private val expenseDetails = OperationDetails.Expense(cashAmd.id, 1_000, null, null)

private val first = Operation(OperationId(Uuid.parse("00000000-0000-0000-0000-000000000101")), newestDay, expenseDetails, null, emptySet(), null, null, null, historyMeta)
private val second = first.copy(id = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000102")))
private val third = first.copy(id = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000103")), date = middleDay)
private val fourth = third.copy(id = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000104")))
private val fifth = third.copy(id = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000105")), date = oldestDay)

private val history = listOf(first, second, third, fourth, fifth)

class HistoryPagingTest {

    @Test
    fun `WHEN there are fewer operations than the limit EXPECT all of them`() {
        // Prepare
        val expected = history

        // Do
        val actual = firstDays(history, 10)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the limit falls in the middle of a day EXPECT the day completed`() {
        // Prepare
        val expected = listOf(first, second, third, fourth)

        // Do
        val actual = firstDays(history, 3)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the limit falls on the border of days EXPECT exactly the limit`() {
        // Prepare
        val expected = listOf(first, second)

        // Do
        val actual = firstDays(history, 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the limit equals the count EXPECT all of them`() {
        // Prepare
        val expected = history

        // Do
        val actual = firstDays(history, history.size)

        // Check
        assertEquals(expected, actual)
    }
}
