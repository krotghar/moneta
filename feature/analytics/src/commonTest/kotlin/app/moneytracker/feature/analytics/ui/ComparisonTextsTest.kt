package app.moneytracker.feature.analytics.ui

import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.analytics.clip
import app.moneytracker.core.analytics.report.ComparisonBase
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private val amd = CurrencyCode("AMD")
private const val T = " ⁠"
private const val NB = " "
private val today = LocalDate(2026, 11, 18)
private val november = AnalyticsPeriod.Month(YearMonth(2026, 11))
private val partialNovember = november.clip(today)
private val endedNovember = november.clip(LocalDate(2026, 12, 2))
private val zero = Money(0, amd)

private fun amd(units: Long) = Money(units * 100, amd)

class ComparisonTextsTest {

    @Test
    fun `WHEN more operations and a smaller ticket EXPECT more often not dearer`() {
        // Prepare
        val expected = WhyVerdict("Чаще, а не дороже:", "лишние 4 раза дали ≈ +8${T}600$NB֏, чек стал меньше на ≈ 1${T}300$NB֏.")

        // Do
        val actual = whyVerdict(frequencyEffect = amd(8_600), ticketEffect = amd(-1_300), extraCount = 4)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one extra operation EXPECT singular words`() {
        // Prepare
        val expected = WhyVerdict("Чаще, а не дороже:", "лишний раз дал ≈ +2${T}000$NB֏.")

        // Do
        val actual = whyVerdict(frequencyEffect = amd(2_000), ticketEffect = zero, extraCount = 1)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only the ticket grew EXPECT dearer not more often`() {
        // Prepare
        val expected = WhyVerdict("Дороже, а не чаще:", "чек стал больше — ≈ +500$NB֏.")

        // Do
        val actual = whyVerdict(frequencyEffect = zero, ticketEffect = amd(500), extraCount = 0)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN fewer operations and a smaller ticket EXPECT rarer and cheaper`() {
        // Prepare
        val expected = WhyVerdict("Реже и дешевле:", "на 2 операции меньше — ≈ −3${T}000$NB֏, чек стал меньше на ≈ 200$NB֏.")

        // Do
        val actual = whyVerdict(frequencyEffect = amd(-3_000), ticketEffect = amd(-200), extraCount = -2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN both effects are under one unit EXPECT as usual`() {
        // Prepare
        val expected = WhyVerdict("Как обычно:", "ни частота, ни чек заметно не изменились.")

        // Do
        val actual = whyVerdict(frequencyEffect = Money(40, amd), ticketEffect = Money(-30, amd), extraCount = 0)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN spent more than the average EXPECT more than usual with percent`() {
        // Prepare
        val expected = "На 19${T}200$NB֏ больше обычного (+6\u00A0%)"

        // Do
        val actual = compareHeadline(amd(19_200), 0.06, ComparisonBase.AVERAGE_3, november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN spent less than the previous month EXPECT less than in that month`() {
        // Prepare
        val expected = "На 5${T}000$NB֏ меньше, чем в октябре (−8\u00A0%)"

        // Do
        val actual = compareHeadline(amd(-5_000), -0.08, ComparisonBase.PREVIOUS, november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a quarter is compared with the previous one EXPECT the previous quarter in words`() {
        // Prepare
        val expected = "На 5${T}000$NB֏ больше, чем в прошлом квартале (+8\u00A0%)"

        // Do
        val actual = compareHeadline(amd(5_000), 0.08, ComparisonBase.PREVIOUS, AnalyticsPeriod.Quarter(2026, 4))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN why is opened against the previous month EXPECT the difference to the previous month`() {
        // Prepare
        val expected = "к прошлому месяцу"

        // Do
        val actual = whyDeltaSuffix(ComparisonBase.PREVIOUS, november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no difference with a year ago EXPECT the same as a year ago`() {
        // Prepare
        val expected = "Столько же, сколько год назад"

        // Do
        val actual = compareHeadline(Money(30, amd), null, ComparisonBase.YEAR_AGO, november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN unfinished month against the previous one EXPECT the same day of it`() {
        // Prepare
        val expected = "К 18 октября"

        // Do
        val actual = baseLabel(ComparisonBase.PREVIOUS, partialNovember)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN unfinished month against the average EXPECT usually by the day`() {
        // Prepare
        val expected = "Обычно к 18-му"

        // Do
        val actual = baseLabel(ComparisonBase.AVERAGE_3, partialNovember)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN ended month against a year ago EXPECT that month with its year`() {
        // Prepare
        val expected = "Ноябрь 2025"

        // Do
        val actual = baseLabel(ComparisonBase.YEAR_AGO, endedNovember)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the day is past the end of the previous month EXPECT its last day`() {
        // Prepare
        val clip = AnalyticsPeriod.Month(YearMonth(2026, 3)).clip(LocalDate(2026, 3, 30))
        val expected = "К 28 февраля"

        // Do
        val actual = baseLabel(ComparisonBase.PREVIOUS, clip)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN unfinished month against the previous one EXPECT the same days in the footnote`() {
        // Prepare
        val expected = "Сравниваем на то же число: 1–18 ноября против 1–18 октября. Категории, где разница меньше 500$NB֏, не показаны."

        // Do
        val actual = compareFootnote(ComparisonBase.PREVIOUS, partialNovember, compareThreshold(amd))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a day under a hundred thousand EXPECT thousands with one decimal`() {
        // Prepare
        val expected = "4,3"

        // Do
        val actual = heatDayLabel(4_300)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a day from a hundred thousand EXPECT whole thousands with k`() {
        // Prepare
        val expected = "254к"

        // Do
        val actual = heatDayLabel(254_100)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a small day spending EXPECT the smallest label not zero`() {
        // Prepare
        val expected = "0,1"

        // Do
        val actual = heatDayLabel(40)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing spent EXPECT no label`() {
        // Do
        val actual = heatDayLabel(0)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN two expenses in two categories EXPECT count and names`() {
        // Prepare
        val expected = "2 расхода · Продукты, Кафе"

        // Do
        val actual = dayCardSubtitle(2, listOf("Продукты", "Кафе"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more than three categories EXPECT three and the rest counted`() {
        // Prepare
        val expected = "5 расходов · Продукты, Кафе, Такси и ещё 2"

        // Do
        val actual = dayCardSubtitle(5, listOf("Продукты", "Кафе", "Такси", "Аптека", "Одежда"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a day of this year EXPECT day and weekday`() {
        // Prepare
        val expected = "18 ноября, среда"

        // Do
        val actual = dayTitle(today, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a day of another year EXPECT the year before the weekday`() {
        // Prepare
        val expected = "18 ноября 2025, вторник"

        // Do
        val actual = dayTitle(LocalDate(2025, 11, 18), today)

        // Check
        assertEquals(expected, actual)
    }
}
