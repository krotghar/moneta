package app.moneta.feature.widgets

import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals

private val AMD = CurrencyCode("AMD")
private val november = YearMonth(2026, 11)
private val december = YearMonth(2026, 12)
private val day18 = LocalDate(2026, 11, 18)
private val day29 = LocalDate(2026, 11, 29)
private val day30 = LocalDate(2026, 11, 30)
private val dec1 = LocalDate(2026, 12, 1)
private val dec27 = LocalDate(2026, 12, 27)

private val allocated410k = Money(410_00000, AMD)
private val canvas = PaceInput.Active(november, day18, allocated410k, Money(248_60000, AMD))
private val faster = PaceInput.Active(november, day18, allocated410k, Money(328_00000, AMD))
private val slower = PaceInput.Active(november, day18, allocated410k, Money(184_50000, AMD))
private val day3 = LocalDate(2026, 11, 3)
private val evenUpper = PaceInput.Active(november, day3, Money(100_000, AMD), Money(20_000, AMD))
private val fasterJustOver = PaceInput.Active(november, day3, Money(100_000, AMD), Money(21_000, AMD))
private val over = PaceInput.Active(november, day18, allocated410k, Money(432_00000, AMD))
private val lastDay = PaceInput.Active(november, day30, allocated410k, Money(360_00000, AMD))
private val longMonth = PaceInput.Active(december, dec1, allocated410k, Money(0, AMD))
private val oneDayLeft = PaceInput.Active(november, day29, allocated410k, Money(360_00000, AMD))
private val twoDaysLeft = PaceInput.Active(december, dec27, allocated410k, Money(360_00000, AMD))
private val fiveDaysLeftIn30 = PaceInput.Active(november, LocalDate(2026, 11, 25), allocated410k, Money(360_00000, AMD))
private val emptyInput = PaceInput.Empty(november)

private fun PaceWidgetUi.data() = this as PaceWidgetUi.Data

class PaceWidgetUiTest {
    @Test
    fun `WHEN pace is even EXPECT canvas texts`() {
        // Prepare
        val expected = listOf(
            "Темп · ноябрь",
            "18 из 30 дней",
            "Осталось на 12 дней",
            "было в конвертах 410 ⁠000 ֏",
            "161 ⁠400 ֏",
            "≈ 13 ⁠450 ֏ в день · 12 дней",
            "Ровно: 61 % денег за 60 % месяца",
        )

        // Do
        val ui = paceWidgetUi(canvas, hidden = false).data()
        val actual = listOf(ui.title, ui.daysText, ui.leftLabel, ui.budgetText, ui.leftAmount, ui.perDayText, ui.note)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money is spent faster than the month EXPECT faster note`() {
        // Prepare
        val expected = "Быстрее месяца: 80 % денег за 60 % месяца"

        // Do
        val actual = paceWidgetUi(faster, hidden = false).data().note

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money is spent slower than the month EXPECT slower note`() {
        // Prepare
        val expected = "Медленнее месяца: 45 % денег за 60 % месяца"

        // Do
        val actual = paceWidgetUi(slower, hidden = false).data().note

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the gap equals the tolerance EXPECT even note`() {
        // Prepare
        val expected = "Ровно: 20 % денег за 10 % месяца"

        // Do
        val actual = paceWidgetUi(evenUpper, hidden = false).data().note

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the gap exceeds the tolerance EXPECT faster note`() {
        // Prepare
        val expected = "Быстрее месяца: 21 % денег за 10 % месяца"

        // Do
        val actual = paceWidgetUi(fasterJustOver, hidden = false).data().note

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN spent exceeds what the envelopes had EXPECT over texts`() {
        // Prepare
        val expected = listOf(
            "Перерасход",
            "−22 ⁠000 ֏",
            "потрачено больше, чем было в конвертах",
            "больше, чем было",
            "Быстрее месяца: 105 % денег за 60 % месяца",
        )

        // Do
        val ui = paceWidgetUi(over, hidden = false).data()
        val actual = listOf(ui.leftLabel, ui.leftAmount, ui.perDayText, ui.perDayShort, ui.note)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN spent exceeds what the envelopes had EXPECT full bar flagged as over`() {
        // Prepare
        val expected = Triple(1f, true, 0.6f)

        // Do
        val ui = paceWidgetUi(over, hidden = false).data()
        val actual = Triple(ui.spentFraction, ui.isOver, ui.elapsedFraction)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN it is the last day EXPECT texts for today`() {
        // Prepare
        val expected = listOf("Осталось на сегодня", "≈ 50 ⁠000 ֏ на сегодня", "≈ 50 ⁠000 ֏ на сегодня")

        // Do
        val ui = paceWidgetUi(lastDay, hidden = false).data()
        val actual = listOf(ui.leftLabel, ui.perDayText, ui.perDayShort)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the month has 31 days EXPECT genitive after from`() {
        // Prepare
        val expected = "1 из 31 дня"

        // Do
        val actual = paceWidgetUi(longMonth, hidden = false).data().daysText

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one day is left EXPECT singular day`() {
        // Prepare
        val expected = "Осталось на 1 день"

        // Do
        val actual = paceWidgetUi(oneDayLeft, hidden = false).data().leftLabel

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN four days are left EXPECT few form`() {
        // Prepare
        val expected = "Осталось на 4 дня"

        // Do
        val actual = paceWidgetUi(twoDaysLeft, hidden = false).data().leftLabel

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN five days are left EXPECT many form`() {
        // Prepare
        val expected = "Осталось на 5 дней"

        // Do
        val actual = paceWidgetUi(fiveDaysLeftIn30, hidden = false).data().leftLabel

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amounts are hidden EXPECT dots instead of sums and the rest in place`() {
        // Prepare
        val expected = listOf(
            "было в конвертах ••• ֏",
            "••• ֏",
            "≈ ••• ֏ в день · 12 дней",
            "Ровно: 61 % денег за 60 % месяца",
            "18 из 30 дней",
        )

        // Do
        val ui = paceWidgetUi(canvas, hidden = true).data()
        val actual = listOf(ui.budgetText, ui.leftAmount, ui.perDayText, ui.note, ui.daysText)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing is allocated EXPECT empty texts of both sizes`() {
        // Prepare
        val expected = PaceWidgetUi.Empty(
            title = "Темп · ноябрь",
            headline = "Бюджет на ноябрь не распределён",
            text = "Распределите деньги по конвертам — покажем, сколько можно тратить в день.",
            compactHeadline = "Бюджет не распределён",
            compactText = "Распределите — покажем темп.",
        )

        // Do
        val actual = paceWidgetUi(emptyInput, hidden = false)

        // Check
        assertEquals(expected, actual)
    }
}
