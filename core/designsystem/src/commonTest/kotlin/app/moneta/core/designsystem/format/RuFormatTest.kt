package app.moneta.core.designsystem.format

import app.moneta.core.model.money.FixedDecimal
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals

private val today = LocalDate(2026, 11, 30)

class RuFormatTest {

    @Test
    fun `WHEN day header of today EXPECT Сегодня with date`() {
        // Prepare
        val expected = "Сегодня, 30 ноября"

        // Do
        val actual = RuDates.dayHeader(today, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN day header of yesterday EXPECT Вчера with date`() {
        // Prepare
        val expected = "Вчера, 29 ноября"

        // Do
        val actual = RuDates.dayHeader(LocalDate(2026, 11, 29), today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN day header of an older day this year EXPECT date and weekday`() {
        // Prepare
        val expected = "28 ноября, суббота"

        // Do
        val actual = RuDates.dayHeader(LocalDate(2026, 11, 28), today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN day header of another year EXPECT year in header`() {
        // Prepare
        val expected = "28 ноября 2025, пятница"

        // Do
        val actual = RuDates.dayHeader(LocalDate(2025, 11, 28), today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN day header of the the last day of the previous year EXPECT year in header`() {
        // Prepare
        val expected = "31 декабря 2025, среда"

        // Do
        val actual = RuDates.dayHeader(LocalDate(2025, 12, 31), LocalDate(2026, 1, 2))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN short date of today EXPECT сегодня`() {
        // Prepare
        val expected = "сегодня"

        // Do
        val actual = RuDates.shortDate(today, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN short date of yesterday EXPECT вчера`() {
        // Prepare
        val expected = "вчера"

        // Do
        val actual = RuDates.shortDate(LocalDate(2026, 11, 29), today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN short date of an older day EXPECT day and short month`() {
        // Prepare
        val expected = "3 ноя"

        // Do
        val actual = RuDates.shortDate(LocalDate(2026, 11, 3), today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN short date of another year EXPECT year after month`() {
        // Prepare
        val expected = "3 ноя 2025"

        // Do
        val actual = RuDates.shortDate(LocalDate(2025, 11, 3), today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN date chip of today EXPECT Сегодня`() {
        // Prepare
        val expected = "Сегодня"

        // Do
        val actual = RuDates.dateChip(today, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN date chip of yesterday EXPECT Вчера`() {
        // Prepare
        val expected = "Вчера"

        // Do
        val actual = RuDates.dateChip(LocalDate(2026, 11, 29), today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN date chip of an older day EXPECT day and short month`() {
        // Prepare
        val expected = "28 ноя"

        // Do
        val actual = RuDates.dateChip(LocalDate(2026, 11, 28), today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month name of the current year EXPECT name only`() {
        // Prepare
        val expected = "Ноябрь"

        // Do
        val actual = RuDates.monthName(YearMonth(2026, 11), 2026)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month name of another year EXPECT name with year`() {
        // Prepare
        val expected = "Ноябрь 2025"

        // Do
        val actual = RuDates.monthName(YearMonth(2025, 11), 2026)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN plural of 1 EXPECT one form`() {
        // Prepare
        val expected = "операция"

        // Do
        val actual = ruPlural(1, "операция", "операции", "операций")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN plural of 2 EXPECT few form`() {
        // Prepare
        val expected = "операции"

        // Do
        val actual = ruPlural(2, "операция", "операции", "операций")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN plural of 5 EXPECT many form`() {
        // Prepare
        val expected = "операций"

        // Do
        val actual = ruPlural(5, "операция", "операции", "операций")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN plural of 11 EXPECT many form`() {
        // Prepare
        val expected = "операций"

        // Do
        val actual = ruPlural(11, "операция", "операции", "операций")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN plural of 21 EXPECT one form`() {
        // Prepare
        val expected = "операция"

        // Do
        val actual = ruPlural(21, "операция", "операции", "операций")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN plural of 112 EXPECT many form`() {
        // Prepare
        val expected = "операций"

        // Do
        val actual = ruPlural(112, "операция", "операции", "операций")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rate is a round number EXPECT two decimals with comma`() {
        // Prepare
        val expected = "387,50"

        // Do
        val actual = formatRate(FixedDecimal.parse("387.5"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rate is above a thousand EXPECT no-break space thousands`() {
        // Prepare
        val expected = "1\u2006\u2060234,57"

        // Do
        val actual = formatRate(FixedDecimal.parse("1234.567"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rate has zero decimals requested EXPECT no comma`() {
        // Prepare
        val expected = "388"

        // Do
        val actual = formatRate(FixedDecimal.parse("387.5"), decimals = 0)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a day of this year in full EXPECT day and weekday`() {
        // Prepare
        val expected = "30 ноября, понедельник"

        // Do
        val actual = RuDates.dayFull(today, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a day of another year in full EXPECT the year before the weekday`() {
        // Prepare
        val expected = "18 ноября 2025, вторник"

        // Do
        val actual = RuDates.dayFull(LocalDate(2025, 11, 18), today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a month is declined EXPECT every case in lower case`() {
        // Prepare
        val expected = listOf("май", "мая", "маю", "мае")

        // Do
        val actual = YearMonth(2026, 5).let { listOf(RuDates.nominative(it), RuDates.genitive(it), RuDates.dative(it), RuDates.prepositional(it)) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN May is shortened EXPECT май alone and мая after a number`() {
        // Prepare
        val expected = listOf("май", "5 мая")

        // Do
        val actual = listOf(RuDates.monthShort(YearMonth(2026, 5)), RuDates.dayMonthShort(LocalDate(2026, 5, 5)))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a month title is asked EXPECT name and year`() {
        // Prepare
        val expected = "Ноябрь 2026"

        // Do
        val actual = RuDates.title(YearMonth(2026, 11))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a compact month of the current year EXPECT the full name`() {
        // Prepare
        val expected = "Декабрь"

        // Do
        val actual = RuDates.monthCompact(YearMonth(2026, 12), 2026)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a compact month of another year EXPECT short name and year`() {
        // Prepare
        val expected = "дек 2025"

        // Do
        val actual = RuDates.monthCompact(YearMonth(2025, 12), 2026)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a long date of the current and another year EXPECT the year only for another one`() {
        // Prepare
        val expected = listOf("30 ноября", "30 ноября 2025")

        // Do
        val actual = listOf(today, LocalDate(2025, 11, 30)).map { RuDates.dayMonthLong(it, today) }

        // Check
        assertEquals(expected, actual)
    }
}
