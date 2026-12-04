package app.moneta.feature.widgets

import app.moneta.core.budget.BudgetHealth
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals

private val AMD = CurrencyCode("AMD")
private val november = YearMonth(2026, 11)
private val today = LocalDate(2026, 11, 18)
private val noOverspend = Money(0, AMD)
private val positive = BudgetHealth.Tracked(november, Money(45_00000, AMD), noOverspend)
private val negative = BudgetHealth.Tracked(november, Money(-11_19000, AMD), noOverspend)
private val zero = BudgetHealth.Tracked(november, Money(0, AMD), noOverspend)

class FreeWidgetUiTest {
    @Test
    fun `WHEN there is free money EXPECT positive tone`() {
        // Prepare
        val expected = FreeWidgetUi("Свободно · ноябрь", "45 ⁠000 ֏", "нераспределено", FreeTone.POSITIVE)

        // Do
        val actual = freeWidgetUi(positive, today, hidden = false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN allocated more than there is EXPECT negative tone`() {
        // Prepare
        val expected = FreeWidgetUi("Свободно · ноябрь", "−11 ⁠190 ֏", "больше, чем есть", FreeTone.NEGATIVE)

        // Do
        val actual = freeWidgetUi(negative, today, hidden = false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN everything is allocated EXPECT zero tone`() {
        // Prepare
        val expected = FreeWidgetUi("Свободно · ноябрь", "0 ֏", "всё распределено", FreeTone.ZERO)

        // Do
        val actual = freeWidgetUi(zero, today, hidden = false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the budget is not started EXPECT dash even when hidden`() {
        // Prepare
        val expected = FreeWidgetUi("Свободно · ноябрь", "—", "бюджет ещё не начат", FreeTone.NOT_STARTED)

        // Do
        val actual = freeWidgetUi(BudgetHealth.NotStarted, today, hidden = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amounts are hidden EXPECT dots`() {
        // Prepare
        val expected = FreeWidgetUi("Свободно · ноябрь", "••• ֏", "нераспределено", FreeTone.POSITIVE)

        // Do
        val actual = freeWidgetUi(positive, today, hidden = true)

        // Check
        assertEquals(expected, actual)
    }
}
