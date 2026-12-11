package app.moneta.feature.analytics.ui

import app.moneta.core.analytics.report.EnvelopePace
import app.moneta.core.analytics.report.PaceBase
import app.moneta.core.analytics.report.PaceReport
import app.moneta.core.analytics.report.PaceStatus
import app.moneta.core.analytics.report.TrendsReport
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

/** Six-per-em space + word joiner between thousands, no-break space before the sign. */
private const val T = " ⁠"
private const val NB = " "

private val rent = CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000a1"))
private val food = CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000a2"))
private val cafe = CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000a3"))
private val taxi = CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000a4"))

private fun envelope(id: CategoryId, allocated: Long, spent: Long) = EnvelopePace(
    categoryId = id,
    allocated = amd(allocated),
    spent = amd(spent),
    spentRatio = if (allocated > 0) spent.toDouble() / allocated else null,
    elapsedRatio = 0.6,
    status = PaceStatus.EVEN,
    isWarning = false,
)

private fun pace(through: LocalDate, vararg envelopes: EnvelopePace) = PaceReport(
    month = YearMonth(2026, 11),
    through = through,
    elapsedRatio = if (through.day == 30) 1.0 else 0.6,
    spent = amd(0),
    cumulative = emptyList(),
    base = PaceBase.PREVIOUS_MONTH,
    baseMonthsUsed = 0,
    baseCumulative = emptyList(),
    baseThroughDay = null,
    baseDate = null,
    delta = null,
    envelopes = envelopes.toList(),
)

private val november18 = LocalDate(2026, 11, 18)
private val november30 = LocalDate(2026, 11, 30)

class SummaryBudgetTest {
    @Test
    fun `WHEN month goes and envelopes are within plan EXPECT what is left with the passed share`() {
        // Prepare
        val report = pace(november18, envelope(rent, 250_000, 250_000), envelope(food, 60_000, 34_812))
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
        )

        // Do
        val actual = budgetMonthUi(report)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelopes spent more than given in total EXPECT overspending amount`() {
        // Prepare
        val report = pace(november18, envelope(food, 60_000, 75_000), envelope(cafe, 10_000, 8_000))
        val expected = Triple("Перерасход", "13${T}000${NB}֏", true)

        // Do
        val ui = budgetMonthUi(report)
        val actual = Triple(ui.label, ui.value, ui.over)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN several envelopes are over EXPECT them by the size of overspending`() {
        // Prepare
        val report = pace(
            november18,
            envelope(food, 60_000, 61_000),
            envelope(rent, 250_000, 250_000),
            envelope(cafe, 10_000, 14_000),
            envelope(taxi, 0, 3_000),
        )
        val expected = listOf(cafe, taxi, food)

        // Do
        val actual = budgetMonthUi(report).overspent

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN spending without category exceeds nothing allocated EXPECT it not among overspent envelopes`() {
        // Prepare
        val report = pace(november18, envelope(CategoryId.UNCATEGORIZED, 0, 20_000), envelope(cafe, 10_000, 14_000))
        val expected = listOf(cafe)

        // Do
        val actual = budgetMonthUi(report).overspent

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month is over EXPECT no marker and no passed share`() {
        // Prepare
        val report = pace(november30, envelope(food, 60_000, 50_000))
        val expected = Pair<Float?, String?>(null, null)

        // Do
        val ui = budgetMonthUi(report)
        val actual = Pair(ui.marker, ui.elapsedLine)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing allocated but spent EXPECT full bar`() {
        // Prepare
        val report = pace(november18, envelope(taxi, 0, 3_000))
        val expected = 1f

        // Do
        val actual = budgetMonthUi(report).fraction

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
    fun `WHEN trends have no rising category EXPECT no trends card`() {
        // Prepare
        val trends = TrendsReport.Ready(window = emptyList(), rising = emptyList(), falling = emptyList(), withoutTrend = emptyList())

        // Do
        val actual = trendsAsCard(trends)

        // Check
        assertEquals(false, actual)
    }

    @Test
    fun `WHEN trends lack history EXPECT no trends card`() {
        // Do
        val actual = trendsAsCard(TrendsReport.NotEnoughHistory(fullMonths = 2))

        // Check
        assertEquals(false, actual)
    }
}
