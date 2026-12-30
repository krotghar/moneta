package app.moneta.feature.analytics.ui

import app.moneta.core.analytics.AnalyticsFlow
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.FlowType
import app.moneta.core.analytics.clip
import app.moneta.core.analytics.report.CategoryDelta
import app.moneta.core.analytics.report.CategoryShare
import app.moneta.core.analytics.report.DayAmount
import app.moneta.core.analytics.report.Delta
import app.moneta.core.analytics.report.DeltaHint
import app.moneta.core.analytics.report.IncomeExpense
import app.moneta.core.analytics.report.IncomeExpenseMonth
import app.moneta.core.analytics.report.PeriodRecords
import app.moneta.core.analytics.report.PeriodReview
import app.moneta.core.analytics.report.TopOperation
import app.moneta.core.designsystem.component.DeltaValue
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.recurring.RecurringPatternKey
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private fun amd(units: Long) = Money(units * 100, AMD)

/** Six-per-em space + word joiner between thousands, no-break space before the sign and the percent. */
private const val T = " ⁠"
private const val NB = " "

private val today = LocalDate(2026, 11, 18)
private val september = AnalyticsPeriod.Month(YearMonth(2026, 9))
private val october = AnalyticsPeriod.Month(YearMonth(2026, 10))
private val november = AnalyticsPeriod.Month(YearMonth(2026, 11))
private val year2025 = AnalyticsPeriod.Year(2025)
private val year2026 = AnalyticsPeriod.Year(2026)

private val food = CategoryId(Uuid.fromLongs(0, 31))
private val taxi = CategoryId(Uuid.fromLongs(0, 33))

private val biggestFlow = AnalyticsFlow(
    operationId = OperationId(Uuid.fromLongs(0, 1)),
    date = LocalDate(2026, 10, 10),
    kind = OperationKind.EXPENSE,
    type = FlowType.EXPENSE,
    categoryId = taxi,
    topCategoryId = taxi,
    accountId = AccountId(Uuid.fromLongs(0, 11)),
    counterAccountId = null,
    payeeId = null,
    tagIds = emptySet(),
    comment = null,
    recurringOperationId = null,
    original = amd(10_000),
    amount = amd(10_000),
    isSavingsTransfer = false,
    recurring = null,
)

private val octoberTotals = IncomeExpense(amd(50_000), amd(20_000), amd(0), amd(30_000), 0.6)
private val septemberTotals = IncomeExpense(amd(20_000), amd(4_000), amd(0), amd(16_000), 0.8)
private val incomeDelta = Delta(amd(20_000), amd(50_000), amd(30_000), 1.5, false)
private val expenseDelta = Delta(amd(4_000), amd(20_000), amd(16_000), 4.0, false)
private val savingsDelta = Delta(amd(16_000), amd(30_000), amd(14_000), 0.875, false)
private val risingFood = CategoryDelta(food, Delta(amd(3_000), amd(8_000), amd(5_000), 5_000.0 / 3_000, false), null)
private val fallingTaxi = CategoryDelta(taxi, Delta(amd(10_000), amd(3_000), amd(-7_000), -0.7, false), null)
private val largestTaxi = CategoryShare(taxi, amd(10_000), 0.5, 1, null)
private val octoberRecords = PeriodRecords(
    maxDay = DayAmount(LocalDate(2026, 10, 10), amd(10_000)),
    noSpendDays = 20,
    elapsedDays = 31,
    maxMonth = null,
    minMonth = null,
    bestSavingsMonth = null,
    bestSavingsOfMonths = null,
)

private val reviewOctober = PeriodReview(
    clip = october.clip(today),
    hasFlows = true,
    totals = octoberTotals,
    base = september,
    baseTotals = septemberTotals,
    income = incomeDelta,
    expense = expenseDelta,
    savings = savingsDelta,
    averageSavingsRate = 0.5,
    averageMonths = 3,
    historyStart = LocalDate(2026, 8, 1),
    rising = risingFood,
    falling = fallingTaxi,
    largest = largestTaxi,
    biggestExpense = TopOperation(1, biggestFlow, 0.5),
    records = octoberRecords,
)
private val reviewNovember = reviewOctober.copy(clip = november.clip(today), base = october)
private val reviewFirstMonth = reviewOctober.copy(
    base = null, baseTotals = null, income = null, expense = null, savings = null, rising = null, falling = null,
)
private val reviewEmptyNovember = reviewOctober.copy(clip = november.clip(today), hasFlows = false)
private val reviewNoIncome = reviewOctober.copy(totals = octoberTotals.copy(income = amd(0), savings = amd(-20_000), savingsRate = null))
private val reviewNoSpending = reviewOctober.copy(
    biggestExpense = null,
    records = octoberRecords.copy(maxDay = null, noSpendDays = 31),
)
private val novemberMaxMonth = IncomeExpenseMonth(
    YearMonth(2026, 11), today, true, IncomeExpense(amd(40_000), amd(30_000), amd(0), amd(10_000), 0.25),
)
private val septemberMonth = IncomeExpenseMonth(YearMonth(2026, 9), LocalDate(2026, 9, 30), false, septemberTotals)
private val reviewYear = reviewOctober.copy(
    clip = year2026.clip(today),
    base = year2025,
    records = octoberRecords.copy(
        noSpendDays = 300,
        elapsedDays = 322,
        maxMonth = novemberMaxMonth,
        minMonth = septemberMonth,
        bestSavingsMonth = septemberMonth,
    ),
)

class ReviewSlidesTest {
    @Test
    fun `WHEN period is an ended quarter EXPECT its last month`() {
        // Prepare
        val expected = september

        // Do
        val actual = reviewPeriod(AnalyticsPeriod.Quarter(2026, 3), today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN period is the current quarter EXPECT the current month not a later one`() {
        // Prepare
        val expected = november

        // Do
        val actual = reviewPeriod(AnalyticsPeriod.Quarter(2026, 4), today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN period is a year EXPECT the same year`() {
        // Prepare
        val expected = year2026

        // Do
        val actual = reviewPeriod(year2026, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN period is a custom range EXPECT the month of its end`() {
        // Prepare
        val expected = october

        // Do
        val actual = reviewPeriod(AnalyticsPeriod.Custom(LocalDate(2026, 9, 20), LocalDate(2026, 10, 14)), today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN ended month has a base EXPECT five slides in the order of the story`() {
        // Prepare
        val expected: List<KClass<out ReviewSlide>> = listOf(
            ReviewSlide.Totals::class,
            ReviewSlide.SavingsRate::class,
            ReviewSlide.Categories::class,
            ReviewSlide.Biggest::class,
            ReviewSlide.Records::class,
        )

        // Do
        val actual = reviewSlides(reviewOctober, today).map { it::class }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN ended month has a base EXPECT the title without a period note and the note against the base month`() {
        // Prepare
        val expected = Triple("Итоги октября", null, "против сентября")

        // Do
        val slide = reviewSlides(reviewOctober, today).filterIsInstance<ReviewSlide.Totals>().first()
        val actual = Triple(slide.title, slide.periodNote, slide.baseNote)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month has not ended EXPECT the note up to the day and the base up to the same day`() {
        // Prepare
        val expected = Pair("по 18 ноября", "к 18 октября")

        // Do
        val slide = reviewSlides(reviewNovember, today).filterIsInstance<ReviewSlide.Totals>().first()
        val actual = Pair(slide.periodNote, slide.baseNote)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month is the first of the history EXPECT the first-month note and no deltas`() {
        // Prepare
        val expected = Pair("Сравнивать пока не с чем: это первый месяц истории", Triple<DeltaValue?, DeltaValue?, DeltaValue?>(null, null, null))

        // Do
        val slide = reviewSlides(reviewFirstMonth, today).filterIsInstance<ReviewSlide.Totals>().first()
        val actual = Pair(slide.baseNote, Triple(slide.incomeDelta, slide.expenseDelta, slide.savingsDelta))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month is the first of the history EXPECT the biggest category with the spent-most note`() {
        // Prepare
        val expected = ReviewSlide.Categories(null, null, largestTaxi, "Больше всего ушло на")

        // Do
        val actual = reviewSlides(reviewFirstMonth, today).filterIsInstance<ReviewSlide.Categories>().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN period has no operations EXPECT the only slide saying so`() {
        // Prepare
        val expected = listOf<ReviewSlide>(ReviewSlide.Empty("В ноябре операций пока нет"))

        // Do
        val actual = reviewSlides(reviewEmptyNovember, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month has no income EXPECT the savings rate text saying it cannot be counted`() {
        // Prepare
        val expected = "Доходов не было — норму не посчитать"

        // Do
        val actual = reviewSlides(reviewNoIncome, today).filterIsInstance<ReviewSlide.SavingsRate>().first().text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month has income but no spending EXPECT no biggest and no records slides`() {
        // Prepare
        val expected: List<KClass<out ReviewSlide>> = listOf(
            ReviewSlide.Totals::class,
            ReviewSlide.SavingsRate::class,
            ReviewSlide.Categories::class,
        )

        // Do
        val actual = reviewSlides(reviewNoSpending, today).map { it::class }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN year has records EXPECT rows of the months the best rate the record day and the days without spending`() {
        // Prepare
        val expected = listOf(
            RecordRow("calendar_month", "Самый дорогой месяц", "30${T}000$NB֏", "Ноябрь · пока"),
            RecordRow("trending_down", "Самый экономный месяц", "4${T}000$NB֏", "Сентябрь"),
            RecordRow("savings", "Лучшая норма сбережений", "80$NB%", "Сентябрь"),
            RecordRow("local_fire_department", "Самый дорогой день", "10${T}000$NB֏", "10 октября", LocalDate(2026, 10, 10)),
            RecordRow("event_available", "Дней без трат", "300 из 322", null),
        )

        // Do
        val actual = reviewSlides(reviewYear, today).filterIsInstance<ReviewSlide.Records>().first().rows

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income and savings changed EXPECT the percent only at the income`() {
        // Prepare
        val expected = Pair(
            DeltaValue.Change("+30${T}000$NB֏ (+150$NB%)", up = true),
            DeltaValue.Change("+14${T}000$NB֏", up = true),
        )

        // Do
        val slide = reviewSlides(reviewOctober, today).filterIsInstance<ReviewSlide.Totals>().first()
        val actual = Pair(slide.incomeDelta, slide.savingsDelta)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN base exists and a category grew EXPECT the grown and the fallen ones`() {
        // Prepare
        val expected = ReviewSlide.Categories(risingFood, fallingTaxi, null, "Больше всего выросла")

        // Do
        val actual = reviewSlides(reviewOctober, today).filterIsInstance<ReviewSlide.Categories>().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN base exists and no category grew EXPECT the note that none did`() {
        // Prepare
        val expected = ReviewSlide.Categories(null, fallingTaxi, null, "Заметно ни одна категория не выросла")

        // Do
        val actual = reviewSlides(reviewOctober.copy(rising = null), today).filterIsInstance<ReviewSlide.Categories>().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category is new or its subscription grew EXPECT the hint words`() {
        // Prepare
        val expected = Pair("новая", "подорожала с ноября")

        // Do
        val actual = Pair(
            deltaHintText(DeltaHint.NewCategory),
            deltaHintText(DeltaHint.PriceIncrease(RecurringPatternKey("p"), LocalDate(2026, 11, 3))),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN year has not ended EXPECT the base note up to the same day of the last year`() {
        // Prepare
        val expected = "к 18 ноября 2025"

        // Do
        val actual = reviewSlides(reviewYear, today).filterIsInstance<ReviewSlide.Totals>().first().baseNote

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN year has ended EXPECT the base note against the last year`() {
        // Prepare
        val expected = "против 2024 года"

        // Do
        val review = reviewYear.copy(clip = year2025.clip(today), base = AnalyticsPeriod.Year(2024))
        val actual = reviewSlides(review, today).filterIsInstance<ReviewSlide.Totals>().first().baseNote

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN year has no base and the history began in the year EXPECT the first-year note`() {
        // Prepare
        val expected = "Сравнивать пока не с чем: это первый год истории"

        // Do
        val review = reviewYear.copy(base = null, historyStart = LocalDate(2026, 9, 1))
        val actual = reviewSlides(review, today).filterIsInstance<ReviewSlide.Totals>().first().baseNote

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN year has no base and the history began in an earlier year EXPECT the note that the last year is incomplete`() {
        // Prepare
        val expected = "Сравнивать не с чем: прошлый год в истории неполный"

        // Do
        val review = reviewYear.copy(base = null, historyStart = LocalDate(2025, 3, 1))
        val actual = reviewSlides(review, today).filterIsInstance<ReviewSlide.Totals>().first().baseNote

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month has not ended EXPECT the base savings rate up to the same day`() {
        // Prepare
        val expected = "прошлый месяц к 18 октября — 80$NB%"

        // Do
        val actual = reviewSlides(reviewNovember, today).filterIsInstance<ReviewSlide.SavingsRate>().first().base

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month is shown EXPECT the average with the number of months`() {
        // Prepare
        val expected = "в среднем ≈${NB}50$NB% за 3 мес."

        // Do
        val actual = reviewSlides(reviewOctober, today).filterIsInstance<ReviewSlide.SavingsRate>().first().average

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only one month is in the average EXPECT no average`() {
        // Prepare
        val expected: String? = null

        // Do
        val actual = reviewSlides(reviewOctober.copy(averageMonths = 1), today).filterIsInstance<ReviewSlide.SavingsRate>().first().average

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN year has ended EXPECT no average it is the rate itself`() {
        // Prepare
        val expected: String? = null

        // Do
        val review = reviewYear.copy(clip = year2025.clip(today), base = AnalyticsPeriod.Year(2024))
        val actual = reviewSlides(review, today).filterIsInstance<ReviewSlide.SavingsRate>().first().average

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month is the best by savings rate EXPECT the number of months`() {
        // Prepare
        val expected: Int? = 5

        // Do
        val review = reviewOctober.copy(records = octoberRecords.copy(bestSavingsOfMonths = 5))
        val actual = reviewSlides(review, today).filterIsInstance<ReviewSlide.SavingsRate>().first().best

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN biggest expense is part of all expenses EXPECT its share`() {
        // Prepare
        val expected = "50${NB}% всех расходов"

        // Do
        val actual = reviewSlides(reviewOctober, today).filterIsInstance<ReviewSlide.Biggest>().first().shareText

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN refunds made expenses smaller than the biggest one EXPECT no share`() {
        // Prepare
        val expected: String? = null

        // Do
        val review = reviewOctober.copy(totals = octoberTotals.copy(expense = amd(5_000)))
        val actual = reviewSlides(review, today).filterIsInstance<ReviewSlide.Biggest>().first().shareText

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN year has no operations EXPECT the year in the text`() {
        // Prepare
        val expected = listOf<ReviewSlide>(ReviewSlide.Empty("В 2025 году операций не было"))

        // Do
        val actual = reviewSlides(reviewOctober.copy(clip = year2025.clip(today), hasFlows = false), today)

        // Check
        assertEquals(expected, actual)
    }
}
