package app.moneta.feature.analytics.ui

import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.clip
import app.moneta.core.analytics.report.CategoryTrend
import app.moneta.core.analytics.report.EnvelopePace
import app.moneta.core.analytics.report.EnvelopePlanFact
import app.moneta.core.analytics.report.IncomeExpense
import app.moneta.core.analytics.report.IncomeExpenseReport
import app.moneta.core.analytics.report.PaceBase
import app.moneta.core.analytics.report.PaceReport
import app.moneta.core.analytics.report.PaceStatus
import app.moneta.core.analytics.report.PlanFactReport
import app.moneta.core.analytics.report.TrendDirection
import app.moneta.core.analytics.report.TrendsReport
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private fun amd(units: Long) = Money(units * 100, AMD)

/** Six-per-em space + word joiner between thousands, no-break space before the sign. */
private const val T = " ⁠"
private const val NB = " "

private val november = YearMonth(2026, 11)
private val november18 = LocalDate(2026, 11, 18)
private val november30 = LocalDate(2026, 11, 30)

private val rent = CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000a1"))
private val food = CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000a2"))
private val cafe = CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000a3"))
private val taxi = CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000a4"))

/** Rent paid: 250 000 of 250 000. */
private val rentPaid = EnvelopePace(rent, amd(250_000), amd(250_000), 1.0, 0.6, PaceStatus.PAID, isWarning = false)

/** Food within plan: 34 812 of 60 000. */
private val foodWithin = EnvelopePace(food, amd(60_000), amd(34_812), 34_812.0 / 60_000, 0.6, PaceStatus.SLOWER, isWarning = false)

/** Food 1 000 over: 61 000 of 60 000. */
private val foodOverBy1000 = EnvelopePace(food, amd(60_000), amd(61_000), 61_000.0 / 60_000, 0.6, PaceStatus.FASTER, isWarning = true)

/** Food 15 000 over: 75 000 of 60 000. */
private val foodOverBy15000 = EnvelopePace(food, amd(60_000), amd(75_000), 75_000.0 / 60_000, 0.6, PaceStatus.FASTER, isWarning = true)

/** Cafe 4 000 over: 14 000 of 10 000. */
private val cafeOverBy4000 = EnvelopePace(cafe, amd(10_000), amd(14_000), 1.4, 0.6, PaceStatus.FASTER, isWarning = true)

/** Cafe within plan: 8 000 of 10 000. */
private val cafeWithin = EnvelopePace(cafe, amd(10_000), amd(8_000), 0.8, 0.6, PaceStatus.FASTER, isWarning = false)

/** Taxi spent 3 000 with an empty envelope. */
private val taxiEmpty = EnvelopePace(taxi, amd(0), amd(3_000), null, 0.6, PaceStatus.NO_ALLOCATION, isWarning = false)

/** November by the 18th: rent paid and food within plan, nothing without a category. */
private val paceWithinPlan = PaceReport(
    month = november,
    through = november18,
    elapsedRatio = 0.6,
    spent = amd(284_812),
    cumulative = List(18) { amd(284_812) },
    base = PaceBase.PREVIOUS_MONTH,
    baseMonthsUsed = 0,
    baseCumulative = emptyList(),
    baseThroughDay = null,
    baseDate = null,
    delta = null,
    envelopes = listOf(rentPaid, foodWithin),
    uncategorizedSpent = amd(0),
)

/** November by the 18th: food 15 000 over, cafe within plan. */
private val paceOverInTotal = paceWithinPlan.copy(envelopes = listOf(foodOverBy15000, cafeWithin))

/** November by the 18th: food, cafe and taxi over by different amounts, rent paid. */
private val paceSeveralOver = paceWithinPlan.copy(envelopes = listOf(foodOverBy1000, rentPaid, cafeOverBy4000, taxiEmpty))

/** November by the 18th: envelopes within plan, 20 000 spent without a category. */
private val paceWithUncategorized = paceWithinPlan.copy(uncategorizedSpent = amd(20_000))

/** The whole November: food within plan. */
private val paceMonthOver = paceWithinPlan.copy(through = november30, elapsedRatio = 1.0, envelopes = listOf(foodWithin))

/** November by the 18th: only taxi spent from an empty envelope. */
private val paceOnlyEmptyEnvelope = paceWithinPlan.copy(envelopes = listOf(taxiEmpty))

/** November by the 18th with nothing spent yet. */
private val paceNothingSpent = paceWithinPlan.copy(spent = amd(0), cumulative = List(18) { amd(0) })

private val risingTransport = CategoryTrend(
    categoryId = taxi,
    direction = TrendDirection.RISING,
    slopePerMonth = amd(1_421),
    average = amd(10_000),
    slopeToAverage = 0.14,
    streakMonths = 4,
    series = emptyList(),
    trendStart = amd(8_000),
    trendEnd = amd(13_000),
)
private val trendsRising = TrendsReport.Ready(window = emptyList(), rising = listOf(risingTransport), falling = emptyList(), withoutTrend = emptyList())
private val trendsFlat = TrendsReport.Ready(window = emptyList(), rising = emptyList(), falling = emptyList(), withoutTrend = emptyList())
private val trendsShort = TrendsReport.NotEnoughHistory(fullMonths = 2)

/** November so far without income: the rate of the period is unknown, the average is 38 %. */
private val incomeNoSalaryYet = IncomeExpenseReport(
    clip = AnalyticsPeriod.Month(november).clip(november18),
    totals = IncomeExpense(amd(0), amd(284_812), amd(0), amd(-284_812), null),
    months = emptyList(),
    averageSavingsRate = 0.38,
    firstMonth = november,
)

/** Cafe over the allocation three months of four. */
private val cafeStablyOver = EnvelopePlanFact(cafe, emptyList(), overspentMonths = 3, isStableOverspending = true, amd(14_220), amd(10_000))
private val planWithStableOverspending = PlanFactReport.Ready(months = emptyList(), envelopes = listOf(cafeStablyOver), totals = emptyList())

class SummaryBudgetTest {
    @Test
    fun `WHEN month goes and envelopes are within plan EXPECT what is left with the passed share`() {
        // Prepare
        val expected = BudgetMonthUi(
            title = "Бюджет ноября",
            label = "Осталось в конвертах",
            value = "25${T}188${NB}֏",
            over = false,
            fraction = (284_812.0 / 310_000).toFloat(),
            marker = 0.6f,
            spentLine = "потрачено 284${T}812 из 310${T}000",
            elapsedLine = "прошло 60${NB}% месяца",
            overspent = emptyList(),
            uncategorizedLine = null,
        )

        // Do
        val actual = budgetMonthUi(paceWithinPlan)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelopes spent more than they had in total EXPECT overspending amount`() {
        // Prepare
        val expected = BudgetMonthUi(
            title = "Бюджет ноября",
            label = "Перерасход",
            value = "13${T}000${NB}֏",
            over = true,
            fraction = 1f,
            marker = 0.6f,
            spentLine = "потрачено 83${T}000 из 70${T}000",
            elapsedLine = "прошло 60${NB}% месяца",
            overspent = listOf(food),
            uncategorizedLine = null,
        )

        // Do
        val actual = budgetMonthUi(paceOverInTotal)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN several envelopes are over EXPECT them by the size of overspending`() {
        // Prepare
        val expected = listOf(cafe, taxi, food)

        // Do
        val actual = budgetMonthUi(paceSeveralOver).overspent

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN spending has no category EXPECT it out of the sums and on a line of its own`() {
        // Prepare
        val expected = BudgetMonthUi(
            title = "Бюджет ноября",
            label = "Осталось в конвертах",
            value = "25${T}188${NB}֏",
            over = false,
            fraction = (284_812.0 / 310_000).toFloat(),
            marker = 0.6f,
            spentLine = "потрачено 284${T}812 из 310${T}000",
            elapsedLine = "прошло 60${NB}% месяца",
            overspent = emptyList(),
            uncategorizedLine = "и ещё 20${T}000${NB}֏ без категории",
        )

        // Do
        val actual = budgetMonthUi(paceWithUncategorized)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month is over EXPECT no marker and no passed share`() {
        // Prepare
        val expected = BudgetMonthUi(
            title = "Бюджет ноября",
            label = "Осталось в конвертах",
            value = "25${T}188${NB}֏",
            over = false,
            fraction = (34_812.0 / 60_000).toFloat(),
            marker = null,
            spentLine = "потрачено 34${T}812 из 60${T}000",
            elapsedLine = null,
            overspent = emptyList(),
            uncategorizedLine = null,
        )

        // Do
        val actual = budgetMonthUi(paceMonthOver)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelopes had nothing but spent EXPECT full bar`() {
        // Prepare
        val expected = 1f

        // Do
        val actual = budgetMonthUi(paceOnlyEmptyEnvelope).fraction

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two envelopes are over EXPECT plural and both names`() {
        // Prepare
        val expected = "2 конверта в перерасходе: Подписки, Кафе"

        // Do
        val actual = overspentEnvelopesText(listOf("Подписки", "Кафе"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN five envelopes are over EXPECT two names and the rest`() {
        // Prepare
        val expected = "5 конвертов в перерасходе: Подписки, Кафе и ещё 3"

        // Do
        val actual = overspentEnvelopesText(listOf("Подписки", "Кафе", "Такси", "Спорт", "Аптека"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a category keeps growing EXPECT trends card`() {
        // Prepare
        val expected = true

        // Do
        val actual = trendsAsCard(trendsRising)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN trends have no rising category EXPECT no trends card`() {
        // Prepare
        val expected = false

        // Do
        val actual = trendsAsCard(trendsFlat)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN trends lack history EXPECT no trends card`() {
        // Prepare
        val expected = false

        // Do
        val actual = trendsAsCard(trendsShort)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN trends lack history EXPECT months collected of required`() {
        // Prepare
        val expected = "2 из 6 мес."

        // Do
        val actual = trendsLineValue(trendsShort)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing grows or falls EXPECT no growth`() {
        // Prepare
        val expected = "роста нет"

        // Do
        val actual = trendsLineValue(trendsFlat)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN period has no income yet EXPECT the average savings rate`() {
        // Prepare
        val expected = "в среднем ≈${NB}38${NB}%"

        // Do
        val actual = incomeLineValue(incomeNoSalaryYet)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an envelope is stably overspent EXPECT their count`() {
        // Prepare
        val expected = "перерасход у 1"

        // Do
        val actual = planFactLineValue(planWithStableOverspending)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget is not started EXPECT no plan value`() {
        // Do
        val actual = planFactLineValue(PlanFactReport.BudgetNotStarted)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN month goes EXPECT spending per passed day`() {
        // Prepare
        val expected = "в среднем ≈${NB}15${T}800${NB}֏ в день"

        // Do
        val actual = perDayLineValue(paceWithinPlan)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing spent EXPECT no per day value`() {
        // Do
        val actual = perDayLineValue(paceNothingSpent)

        // Check
        assertNull(actual)
    }
}
