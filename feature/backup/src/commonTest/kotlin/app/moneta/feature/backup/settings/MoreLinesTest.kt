package app.moneta.feature.backup.settings

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val meta = RecordMeta(Instant.fromEpochSeconds(0), Instant.fromEpochSeconds(0), null, AuthorId(Uuid.fromLongs(0, 1)))
private val card = AccountId(Uuid.fromLongs(1, 1))
private val rentId = CategoryId(Uuid.fromLongs(2, 1))
private val homeId = CategoryId(Uuid.fromLongs(2, 2))
private val home = Category(homeId, null, "Жильё", CategoryKind.EXPENSE, false, false, null, null, null, meta)
private val rentCategory = Category(rentId, homeId, "Аренда", CategoryKind.EXPENSE, false, false, null, null, null, meta)
private val names = MoreNames(categories = mapOf(homeId to home, rentId to rentCategory), payees = emptyMap(), accounts = mapOf(card to "Карта"))
private val today = LocalDate(2026, 12, 1)

private fun monthly(n: Long, start: LocalDate, categoryId: CategoryId?, comment: String?, count: Int? = null) = RecurringOperation(
    id = RecurringOperationId(Uuid.fromLongs(3, n)),
    details = OperationDetails.Expense(card, 100_000, categoryId, null),
    comment = comment,
    rule = RecurrenceRule(start, null, PeriodUnit.MONTH, 1, monthDay = start.day, count = count),
    externalRef = null,
    meta = meta,
)

private val rent = monthly(1, LocalDate(2026, 10, 10), rentId, null)
private val netflix = monthly(2, LocalDate(2026, 11, 20), null, "Netflix")

class MoreLinesTest {

    @Test
    fun `WHEN rules are active EXPECT their count and the nearest by its date`() {
        // Prepare
        val handled = setOf(
            OccurrenceKey(rent.id, LocalDate(2026, 10, 10)),
            OccurrenceKey(rent.id, LocalDate(2026, 11, 10)),
            OccurrenceKey(netflix.id, LocalDate(2026, 11, 20)),
        )
        val expected = "2 активных · ближайший — Жильё / Аренда, 10 дек"

        // Do
        val actual = MoreLines.recurring(listOf(netflix, rent), handled, today, names)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the nearest occurrence is overdue EXPECT it waits since its date`() {
        // Prepare
        val rule = monthly(3, LocalDate(2026, 11, 10), rentId, null)
        val expected = "1 активный · ближайший — Жильё / Аренда, ждёт с 10 ноя"

        // Do
        val actual = MoreLines.recurring(listOf(rule), emptySet(), today, names)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only a one-time future operation is planned EXPECT no recurring ones`() {
        // Prepare
        val oneTime = monthly(4, LocalDate(2026, 12, 15), rentId, null, count = 1)
        val expected = MoreLines.NO_RECURRING

        // Do
        val actual = MoreLines.recurring(listOf(oneTime), emptySet(), today, names)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payees counted EXPECT plural form`() {
        // Prepare
        val expected = listOf(MoreLines.NO_PAYEES, "1 получатель · по частоте", "3 получателя · по частоте", "124 получателя · по частоте")

        // Do
        val actual = listOf(0, 1, 3, 124).map(MoreLines::payees)

        // Check
        assertEquals(expected, actual)
    }
}
