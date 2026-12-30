package app.moneta.feature.analytics.ios

import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.clip
import app.moneta.core.analytics.report.ComparisonBase
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.nearAmount
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals

private val today = LocalDate(2027, 1, 30)

/** Spaces of any kind as one. */
private fun String.plain() = replace("\u2060", "").replace('\u2006', ' ').replace('\u00A0', ' ')

class ReportWordsTest {
    private val amd = CurrencyCode("AMD")

    @Test
    fun `an average is rounded by its size and keeps the sign`() {
        fun near(drams: Long) = nearAmount(Money(drams * 100, amd), AmountSign.Explicit).plain()
        assertEquals("≈ +232 000 ֏", near(232_499))
        assertEquals("≈ −4 300 ֏", near(-4_250))
        assertEquals("≈ +1 230 000 ֏", near(1_234_000))
        assertEquals("≈ +45 ֏", near(45))
        assertEquals("≈ 0 ֏", near(0))
    }

    @Test
    fun `an unfinished month is compared with the same day and names the other year`() {
        val clip = AnalyticsPeriod.Month(YearMonth(2027, 1)).clip(today)
        assertEquals("к 30 декабря 2026", againstText(ComparisonBase.PREVIOUS, clip, today))
        assertEquals("к среднему за 3 месяца на 30-е", againstText(ComparisonBase.AVERAGE_3, clip, today))
    }

    @Test
    fun `a finished month is compared with a whole one`() {
        val clip = AnalyticsPeriod.Month(YearMonth(2026, 12)).clip(today)
        assertEquals("к ноябрю 2026", againstText(ComparisonBase.PREVIOUS, clip, today))
        assertEquals("к декабрю 2025", againstText(ComparisonBase.YEAR_AGO, clip, today))
        assertEquals("за месяц", spanText(clip))
    }
}
