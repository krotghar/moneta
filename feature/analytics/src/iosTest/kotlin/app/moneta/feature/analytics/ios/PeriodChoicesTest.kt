package app.moneta.feature.analytics.ios

import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.clip
import app.moneta.core.analytics.report.ComparisonBase
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals

private val today = LocalDate(2026, 12, 30)

class PeriodChoicesTest {
    @Test
    fun `quarters and years go from the current one back to the first of the history`() {
        val choices = periodChoices(AnalyticsPeriod.Quarter(2026, 3), LocalDate(2026, 2, 10), today, {}, {})
        assertEquals(listOf("IV квартал 2026", "III квартал 2026", "II квартал 2026", "I квартал 2026"), choices[0].children.map { it.title })
        assertEquals(listOf(false, true, false, false), choices[0].children.map { it.selected })
        assertEquals(listOf("2026"), choices[1].children.map { it.title })
        assertEquals(listOf("Декабрь 2026", "Февраль 2026"), choices.drop(3).map { it.title }.let { listOf(it.first(), it.last()) })
    }

    @Test
    fun `without a history there is only what goes on now`() {
        val choices = periodChoices(AnalyticsPeriod.Month(YearMonth(2026, 12)), null, today, {}, {})
        assertEquals(listOf(1, 1), choices.take(2).map { it.children.size })
        assertEquals(listOf("Декабрь 2026"), choices.drop(3).map { it.title })
    }

    @Test
    fun `an unfinished quarter is compared with the same day of the previous one`() {
        val clip = AnalyticsPeriod.Quarter(2026, 4).clip(today)
        assertEquals("за 91 день", spanText(clip))
        assertEquals("к 29 сентября", againstText(ComparisonBase.PREVIOUS, clip, today))
        assertEquals("к среднему за 3 квартала на тот же день", againstText(ComparisonBase.AVERAGE_3, clip, today))
    }

    @Test
    fun `finished periods are named as a whole`() {
        val quarter = AnalyticsPeriod.Quarter(2026, 3).clip(today)
        val year = AnalyticsPeriod.Year(2025).clip(today)
        assertEquals("за квартал", spanText(quarter))
        assertEquals("к прошлому кварталу", againstText(ComparisonBase.PREVIOUS, quarter, today))
        assertEquals("к тому же кварталу год назад", againstText(ComparisonBase.YEAR_AGO, quarter, today))
        assertEquals("к прошлому году", againstText(ComparisonBase.YEAR_AGO, year, today))
        assertEquals("Больше, чем в прошлом году", comparedTitle("Больше", ComparisonBase.PREVIOUS, year))
    }
}
