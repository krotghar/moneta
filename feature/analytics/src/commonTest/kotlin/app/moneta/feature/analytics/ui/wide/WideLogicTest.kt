package app.moneta.feature.analytics.ui.wide

import androidx.compose.ui.input.key.Key
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.AnalyticsWarning
import app.moneta.core.analytics.report.CalendarDay
import app.moneta.core.analytics.report.CalendarMonth
import app.moneta.core.analytics.report.HeatLevel
import app.moneta.core.designsystem.component.MtShortcut
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationId
import app.moneta.feature.analytics.state.AnalyticsRefs
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val today = LocalDate(2026, 11, 18)
private val refs = AnalyticsRefs(emptyList(), emptyList(), emptyList(), emptyList())

private fun missing(day: Int) = AnalyticsWarning.MissingRate(OperationId(Uuid.fromLongs(0, day.toLong())), LocalDate(2026, 11, day), USD)

private fun november(amounts: Map<Int, Long>) = CalendarMonth(
    YearMonth(2026, 11),
    (1..30).map { day ->
        CalendarDay(LocalDate(2026, 11, day), Money(amounts[day] ?: 0, AMD), HeatLevel.NONE, isFuture = day > today.day)
    },
    emptyList(),
    Money(0, AMD),
)

class WideLogicTest {
    @Test
    fun `WHEN month is inside the window EXPECT window up to the current month`() {
        // Prepare
        val expected = listOf(YearMonth(2026, 11), YearMonth(2026, 11), YearMonth(2026, 5))

        // Do
        val actual = listOf(YearMonth(2026, 11), YearMonth(2026, 6), YearMonth(2026, 5)).map { windowEnd(it, YearMonth(2026, 11), 6) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN months over usual EXPECT colour only from eight percent on`() {
        // Prepare
        val expected = listOf(0, 0, 0, 1, 2, 3, 4)

        // Do
        val actual = listOf(null, 0.5, 1.08, 1.1, 1.3, 1.7, 2.3).map(::heatStep)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN arrows go past the edges EXPECT the edge`() {
        // Prepare
        val rows = listOf("a", "b")
        val columns = listOf(1, 2)
        val expected = listOf(GridSpot("a", 2), GridSpot("b", 2), GridSpot("a", 1), GridSpot("b", null), null)

        // Do
        val actual = listOf(
            gridStep(null, rows, columns, 1, 0),
            gridStep(GridSpot("b", 2), rows, columns, 1, 1),
            gridStep(GridSpot("a", 1), rows, columns, -1, -1),
            gridStep(GridSpot("a", null), rows, emptyList(), 1, 0),
            gridStep(null, emptyList(), columns, 1, 0),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reports are stepped past the last EXPECT the first`() {
        // Prepare
        val expected = listOf(WideReport.Overview, WideReport.AgeOfMoney)

        // Do
        val actual = listOf(WideReport.AgeOfMoney.next(1), WideReport.Overview.next(-1))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN bracket is pressed with Ctrl EXPECT it left alone`() {
        // Prepare
        val expected = listOf(AnalyticsKey.PreviousPeriod, AnalyticsKey.NextReport, null)

        // Do
        val actual = listOf(
            MtShortcut(Key.LeftBracket), MtShortcut(Key.RightBracket, shift = true), MtShortcut(Key.LeftBracket, command = true),
        ).map(::analyticsKey)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rates are missing EXPECT currency dates and what is left out in words`() {
        // Prepare
        val account = AccountId(Uuid.fromLongs(0, 1))
        val expected = listOf(
            "Нет курса $ на 3 ноября, 5 ноября: операций не вошло в отчёт — 2",
            "Нет курса $ на 30 сентября 2025: без остатка «Счёт»",
        )

        // Do
        val warnings = listOf(missing(5), missing(3), AnalyticsWarning.MissingBalanceRate(account, LocalDate(2025, 9, 30), USD))
        val actual = missingRateLines(warnings, refs, today) { "$" }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN period ends after today EXPECT the current month of it`() {
        // Prepare
        val expected = listOf(YearMonth(2026, 11), YearMonth(2026, 11), YearMonth(2026, 9))

        // Do
        val actual = listOf(AnalyticsPeriod.Year(2026), AnalyticsPeriod.Quarter(2026, 4), AnalyticsPeriod.Quarter(2026, 3)).map { monthOf(it, today) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN day is stepped after today EXPECT it stays`() {
        // Prepare
        val expected = listOf(today, today, LocalDate(2026, 11, 11), LocalDate(2026, 11, 3))

        // Do
        val month = november(emptyMap())
        val actual = listOf(
            stepDay(null, -1, month, today),
            stepDay(today, 1, month, today),
            stepDay(today, -7, month, today),
            stepDay(LocalDate(2026, 11, 3), -7, month, today),
        )

        // Check
        assertEquals(expected, actual)
    }
}
