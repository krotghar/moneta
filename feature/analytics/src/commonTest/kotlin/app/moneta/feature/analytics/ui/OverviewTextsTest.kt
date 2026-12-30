package app.moneta.feature.analytics.ui

import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.clip
import app.moneta.core.analytics.report.ComparisonBase
import app.moneta.core.analytics.report.Delta
import app.moneta.core.analytics.report.EnvelopePace
import app.moneta.core.analytics.report.PaceBase
import app.moneta.core.analytics.report.PaceReport
import app.moneta.core.analytics.report.PaceStatus
import app.moneta.core.analytics.report.ReservePoint
import app.moneta.core.analytics.report.TrendDirection
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private fun amd(units: Long) = Money(units * 100, AMD)

/** Six-per-em space + word joiner between thousands, no-break space before the sign, U+2212 minus. */
private const val T = " ⁠"
private const val NB = " "
private const val M = "−"

private val today = LocalDate(2026, 11, 18)
private val november = AnalyticsPeriod.Month(YearMonth(2026, 11))
private val october = AnalyticsPeriod.Month(YearMonth(2026, 10))
private val cafe = CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000c1"))

/** November by the 18th: 368 200 against 341 700 on 18 October. */
private val paceNovember = PaceReport(
    month = YearMonth(2026, 11),
    through = today,
    elapsedRatio = 0.6,
    spent = amd(368_200),
    cumulative = List(18) { amd(368_200) },
    base = PaceBase.PREVIOUS_MONTH,
    baseMonthsUsed = 1,
    baseCumulative = List(30) { amd(341_700) },
    baseThroughDay = amd(341_700),
    baseDate = LocalDate(2026, 10, 18),
    delta = Delta(amd(341_700), amd(368_200), amd(26_500), 26_500.0 / 341_700, isNew = false),
    envelopes = emptyList(),
    uncategorizedSpent = amd(0),
)

class OverviewTextsTest {

    @Test
    fun `WHEN today is the last day of the month EXPECT the pace named against whole months`() {
        // Prepare
        val lastDay = paceNovember.copy(through = LocalDate(2026, 11, 30), baseDate = LocalDate(2026, 10, 31))
        val expected = listOf("чем в октябре", "чем обычно", "чем в ноябре 2025")

        // Do
        val actual = PaceBase.entries.map { paceBaseReference(lastDay.copy(base = it)) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the period is a year EXPECT base options named by the year`() {
        // Prepare
        val expected = listOf("Прошлый год", "Среднее 3 периодов", "Год назад")

        // Do
        val actual = comparisonBaseOptions(AnalyticsPeriod.Year(2026))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the base options are short for a month EXPECT the average in two words`() {
        // Prepare
        val expected = listOf("Месяц назад", "В среднем", "Год назад")

        // Do
        val actual = comparisonBaseOptions(AnalyticsPeriod.Month(YearMonth(2026, 11)), short = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the base options are short for a year EXPECT both long names cut`() {
        // Prepare
        val expected = listOf("Прошлый", "В среднем", "Год назад")

        // Do
        val actual = comparisonBaseOptions(AnalyticsPeriod.Year(2026), short = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN pace spent more than the previous month EXPECT days and the difference to the same day`() {
        // Prepare
        val expected = "за 18 дней · на 26${T}500${NB}֏ больше, чем к 18 октября"

        // Do
        val actual = paceSummaryNote(paceNovember)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN pace head against the average EXPECT usual day and percent`() {
        // Prepare
        val expected = "на 26${T}500${NB}֏ больше, чем обычно к 18-му (+8\u00A0%)"

        // Do
        val actual = paceHeadNote(paceNovember.copy(base = PaceBase.AVERAGE_3, baseDate = null))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN pace is against a year ago EXPECT the day with its year`() {
        // Prepare
        val expected = "на 26${T}500${NB}֏ больше, чем к 18 ноября 2025 (+8\u00A0%)"

        // Do
        val actual = paceHeadNote(paceNovember.copy(base = PaceBase.YEAR_AGO, baseDate = LocalDate(2025, 11, 18)))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there was no history a year ago EXPECT since when there is`() {
        // Prepare
        val expected = "Год назад записей нет — история начинается с марта 2026"

        // Do
        val actual = paceNoBaseNote(paceNovember.copy(base = PaceBase.YEAR_AGO, baseMonthsUsed = 0), LocalDate(2026, 3, 9))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the average base used three months EXPECT their short range`() {
        // Prepare
        val expected = "среднее за авг – окт"

        // Do
        val actual = paceBaseName(YearMonth(2026, 11), PaceBase.AVERAGE_3, monthsUsed = 3)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope spends faster than the month EXPECT share and what is left`() {
        // Prepare
        val envelope = EnvelopePace(cafe, amd(30_000), amd(28_900), 28_900.0 / 30_000, 0.6, PaceStatus.FASTER, isWarning = true)
        val expected = "Быстрее месяца: 96\u00A0% — осталось 1${T}100"

        // Do
        val actual = envelopePaceNote(envelope)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope spent exactly its allocation EXPECT paid note`() {
        // Prepare
        val envelope = EnvelopePace(cafe, amd(250_000), amd(250_000), 1.0, 0.6, PaceStatus.PAID, isWarning = false)
        val expected = "Оплачено"

        // Do
        val actual = envelopePaceNote(envelope)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope spends evenly EXPECT money share against month share`() {
        // Prepare
        val envelope = EnvelopePace(cafe, amd(60_000), amd(41_300), 41_300.0 / 60_000, 0.6, PaceStatus.EVEN, isWarning = false)
        val expected = "Ровно: 69\u00A0% денег за 60\u00A0% месяца"

        // Do
        val actual = envelopePaceNote(envelope)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN trends rise and fall EXPECT window and plural counts`() {
        // Prepare
        val window = (5..10).map { YearMonth(2026, it) }
        val expected = "май – октябрь · растут 2, падает 1"

        // Do
        val actual = trendsSummaryLine(window, rising = 2, falling = 1)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the trend streak is zero EXPECT no streak text`() {
        // Prepare
        val expected: String? = null

        // Do
        val actual = trendStreakText(TrendDirection.RISING, 0)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the category rose five months in a row EXPECT the plate title with months`() {
        // Prepare
        val expected = "Растёт 5 месяцев подряд"

        // Do
        val actual = trendPlateTitle(TrendDirection.RISING, 5)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more names than shown EXPECT the rest counted`() {
        // Prepare
        val expected = "Жильё, Транспорт, Подписки, Здоровье и ещё 3"

        // Do
        val actual = namesWithRest(listOf("Жильё", "Транспорт", "Подписки", "Здоровье", "Спорт", "Одежда", "Другое"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two full months and the current is running EXPECT their names and the current month note`() {
        // Prepare
        val expected = "Тренд видно по 6 полным месяцам. Сейчас есть 2: сентябрь и октябрь. Ноябрь войдёт, когда закончится."

        // Do
        val actual = notEnoughTrendsText(fullMonths = 2, required = 6, period = november, today = today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN base labels of a running month EXPECT same day labels`() {
        // Prepare
        val clip = november.clip(today)
        val expected = listOf("К 18 октября", "Обычно к 18-му", "К 18 ноября 2025")

        // Do
        val actual = ComparisonBase.entries.map { comparisonBaseLabel(it, november, clip) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN base labels of a finished month EXPECT whole period labels`() {
        // Prepare
        val clip = october.clip(today)
        val expected = listOf("Сентябрь", "Среднее 3 мес.", "Год назад")

        // Do
        val actual = ComparisonBase.entries.map { comparisonBaseLabel(it, october, clip) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN total grew against the base EXPECT lowercased label sum and percent`() {
        // Prepare
        val delta = Delta(amd(341_700), amd(368_200), amd(26_500), 26_500.0 / 341_700, isNew = false)
        val expected = "к 18 октября +26${T}500${NB}֏ (+8\u00A0%)"

        // Do
        val actual = deltaAgainst("К 18 октября", delta)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN spending fell against the previous month by the same day EXPECT less with percent`() {
        // Prepare
        val delta = Delta(amd(400_000), amd(376_000), amd(-24_000), -0.06, isNew = false)
        val expected = "На 6\u00A0% меньше, чем к 18 октября"

        // Do
        val actual = compareHead(delta, november, november.clip(today))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reserve is estimated by two months EXPECT rough value and note`() {
        // Prepare
        val point = ReservePoint(YearMonth(2026, 11), today, amd(600_000), amd(350_000), 1.71, monthsUsed = 2, isRough = true)
        val expected = "≈ 1,7 мес." to "накопления / средний расход · по 2 месяцам — пока грубо"

        // Do
        val actual = reserveTexts(point)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the period month is running EXPECT usual by the day change and share`() {
        // Prepare
        val delta = Delta(amd(21_600), amd(28_900), amd(7_300), 7_300.0 / 21_600, isNew = false)
        val expected = "обычно к 18-му 21${T}600${NB}֏ · +7${T}300${NB}֏ (+34\u00A0%) · 8\u00A0% всех расходов"

        // Do
        val actual = categoryPeriodNote(delta, 0.08, november.clip(today))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a month below the average EXPECT signed difference to the average`() {
        // Prepare
        val expected = "к среднему за 3 мес. ${M}12${T}000${NB}֏"

        // Do
        val actual = againstAverageNote(amd(18_100), amd(30_100))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a month of the previous year EXPECT the year in the heading`() {
        // Prepare
        val expected = "Декабрь 2025"

        // Do
        val actual = monthHeading(YearMonth(2025, 12), isPartial = false, through = today, lastMonth = YearMonth(2026, 11))

        // Check
        assertEquals(expected, actual)
    }
}
