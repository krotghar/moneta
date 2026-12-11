package app.moneta.core.designsystem.format

import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.recurring.RecurrenceRule
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

private val dec10 = LocalDate(2026, 12, 10)
private val today = LocalDate(2026, 12, 1)

class RecurrenceTextTest {

    @Test
    fun `WHEN every day EXPECT every day text`() {
        // Prepare
        val expected = "каждый день"

        // Do
        val actual = RecurrenceText.describe(RecurrenceRule(dec10, null, PeriodUnit.DAY, 1))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN every 30 days EXPECT once in 30 days`() {
        // Prepare
        val expected = "раз в 30 дней"

        // Do
        val actual = RecurrenceText.describe(RecurrenceRule(dec10, null, PeriodUnit.DAY, 30))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN weekly on Wednesday and Saturday EXPECT weekdays listed`() {
        // Prepare
        val expected = "каждую неделю, ср и сб"

        // Do
        val actual = RecurrenceText.describe(
            RecurrenceRule(dec10, null, PeriodUnit.WEEK, 1, weekdays = setOf(DayOfWeek.SATURDAY, DayOfWeek.WEDNESDAY)),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN every 2 weeks without weekdays EXPECT weekday of start`() {
        // Prepare
        val expected = "раз в 2 недели, чт"

        // Do
        val actual = RecurrenceText.describe(RecurrenceRule(dec10, null, PeriodUnit.WEEK, 2))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN monthly on the 10th EXPECT every month on the 10th`() {
        // Prepare
        val expected = "каждый месяц, 10-го"

        // Do
        val actual = RecurrenceText.describe(RecurrenceRule(dec10, null, PeriodUnit.MONTH, 1))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN monthly on last day EXPECT last day text`() {
        // Prepare
        val expected = "каждый месяц, в последний день"

        // Do
        val actual = RecurrenceText.describe(RecurrenceRule(dec10, null, PeriodUnit.MONTH, 1, monthDay = 31))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN every 3 months EXPECT once in 3 months`() {
        // Prepare
        val expected = "раз в 3 месяца, 10-го"

        // Do
        val actual = RecurrenceText.describe(RecurrenceRule(dec10, null, PeriodUnit.MONTH, 3))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN yearly EXPECT every year with the date`() {
        // Prepare
        val expected = "каждый год, 10 декабря"

        // Do
        val actual = RecurrenceText.describe(RecurrenceRule(dec10, null, PeriodUnit.YEAR, 1))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no end EXPECT without ending`() {
        // Prepare
        val expected = "без окончания"

        // Do
        val actual = RecurrenceText.ending(RecurrenceRule(dec10, null, PeriodUnit.MONTH, 1))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN end date EXPECT until date with year`() {
        // Prepare
        val expected = "до 10 июня 2027"

        // Do
        val actual = RecurrenceText.ending(RecurrenceRule(dec10, LocalDate(2027, 6, 10), PeriodUnit.MONTH, 1))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN count EXPECT payments and last one`() {
        // Prepare
        val expected = "12 платежей, последний 20 окт"

        // Do
        val actual = RecurrenceText.ending(RecurrenceRule(LocalDate(2025, 11, 20), null, PeriodUnit.MONTH, 1, count = 12))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN weekly on two days EXPECT weekdays as badge`() {
        // Prepare
        val expected = "ср и сб"

        // Do
        val actual = RecurrenceText.frequencyBadge(
            RecurrenceRule(dec10, null, PeriodUnit.WEEK, 1, weekdays = setOf(DayOfWeek.WEDNESDAY, DayOfWeek.SATURDAY)),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN monthly EXPECT monthly badge`() {
        // Prepare
        val expected = "ежемесячно"

        // Do
        val actual = RecurrenceText.frequencyBadge(RecurrenceRule(dec10, null, PeriodUnit.MONTH, 1))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN every 30 days EXPECT days badge`() {
        // Prepare
        val expected = "раз в 30 дн."

        // Do
        val actual = RecurrenceText.frequencyBadge(RecurrenceRule(dec10, null, PeriodUnit.DAY, 30))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN date is today EXPECT today badge`() {
        // Prepare
        val expected = "сегодня"

        // Do
        val actual = RecurrenceText.dueBadge(today, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN date is overdue EXPECT waiting since badge`() {
        // Prepare
        val expected = "ждёт с 28 ноя"

        // Do
        val actual = RecurrenceText.dueBadge(LocalDate(2026, 11, 28), today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN next is overdue EXPECT waiting since`() {
        // Prepare
        val expected = "ждёт с 28 ноя"

        // Do
        val actual = RecurrenceText.nextLabel(LocalDate(2026, 11, 28), today, finished = false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN next is today EXPECT today`() {
        // Prepare
        val expected = "сегодня"

        // Do
        val actual = RecurrenceText.nextLabel(today, today, finished = false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN next is tomorrow EXPECT tomorrow`() {
        // Prepare
        val expected = "завтра"

        // Do
        val actual = RecurrenceText.nextLabel(LocalDate(2026, 12, 2), today, finished = false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN next is later EXPECT short date`() {
        // Prepare
        val expected = "5 дек"

        // Do
        val actual = RecurrenceText.nextLabel(LocalDate(2026, 12, 5), today, finished = false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule is finished EXPECT finished label`() {
        // Prepare
        val expected = "завершена"

        // Do
        val actual = RecurrenceText.nextLabel(null, today, finished = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN date helpers used EXPECT day with weekday and month`() {
        // Prepare
        val expected = "10 декабря, чт"

        // Do
        val actual = RuDates.dayWithWeekday(dec10)

        // Check
        assertEquals(expected, actual)
    }
}
