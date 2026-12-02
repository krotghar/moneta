package app.moneta.core.model.recurring

import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.PeriodUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private val start = LocalDate(2026, 12, 1)

class RecurrenceRuleTest {

    @Test
    fun `WHEN step is zero EXPECT invalid input`() {
        // Prepare
        val expected = DomainException.InvalidInput::class

        // Do
        val actual = assertFailsWith<DomainException.InvalidInput> { RecurrenceRule(start, null, PeriodUnit.DAY, 0) }

        // Check
        assertEquals(expected, actual::class)
    }

    @Test
    fun `WHEN weekdays set on monthly rule EXPECT invalid input`() {
        // Prepare
        val expected = DomainException.InvalidInput::class

        // Do
        val actual = assertFailsWith<DomainException.InvalidInput> {
            RecurrenceRule(start, null, PeriodUnit.MONTH, 1, weekdays = setOf(DayOfWeek.MONDAY))
        }

        // Check
        assertEquals(expected, actual::class)
    }

    @Test
    fun `WHEN month day set on weekly rule EXPECT invalid input`() {
        // Prepare
        val expected = DomainException.InvalidInput::class

        // Do
        val actual = assertFailsWith<DomainException.InvalidInput> {
            RecurrenceRule(start, null, PeriodUnit.WEEK, 1, monthDay = 10)
        }

        // Check
        assertEquals(expected, actual::class)
    }

    @Test
    fun `WHEN month day is zero EXPECT invalid input`() {
        // Prepare
        val expected = DomainException.InvalidInput::class

        // Do
        val actual = assertFailsWith<DomainException.InvalidInput> {
            RecurrenceRule(start, null, PeriodUnit.MONTH, 1, monthDay = 0)
        }

        // Check
        assertEquals(expected, actual::class)
    }

    @Test
    fun `WHEN month day is 32 EXPECT invalid input`() {
        // Prepare
        val expected = DomainException.InvalidInput::class

        // Do
        val actual = assertFailsWith<DomainException.InvalidInput> {
            RecurrenceRule(start, null, PeriodUnit.MONTH, 1, monthDay = 32)
        }

        // Check
        assertEquals(expected, actual::class)
    }

    @Test
    fun `WHEN count and end date both set EXPECT invalid input`() {
        // Prepare
        val expected = DomainException.InvalidInput::class

        // Do
        val actual = assertFailsWith<DomainException.InvalidInput> {
            RecurrenceRule(start, LocalDate(2027, 1, 1), PeriodUnit.MONTH, 1, count = 3)
        }

        // Check
        assertEquals(expected, actual::class)
    }

    @Test
    fun `WHEN count is zero EXPECT invalid input`() {
        // Prepare
        val expected = DomainException.InvalidInput::class

        // Do
        val actual = assertFailsWith<DomainException.InvalidInput> {
            RecurrenceRule(start, null, PeriodUnit.MONTH, 1, count = 0)
        }

        // Check
        assertEquals(expected, actual::class)
    }

    @Test
    fun `WHEN end date before start EXPECT invalid input`() {
        // Prepare
        val expected = DomainException.InvalidInput::class

        // Do
        val actual = assertFailsWith<DomainException.InvalidInput> {
            RecurrenceRule(start, LocalDate(2026, 11, 30), PeriodUnit.MONTH, 1)
        }

        // Check
        assertEquals(expected, actual::class)
    }

    @Test
    fun `WHEN weekdays empty EXPECT effective weekday of start date`() {
        // Prepare
        val expected = setOf(DayOfWeek.TUESDAY)

        // Do
        val actual = RecurrenceRule(start, null, PeriodUnit.WEEK, 1).effectiveWeekdays

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month day null EXPECT effective day of start date`() {
        // Prepare
        val expected = 1

        // Do
        val actual = RecurrenceRule(start, null, PeriodUnit.MONTH, 1).effectiveMonthDay

        // Check
        assertEquals(expected, actual)
    }
}
