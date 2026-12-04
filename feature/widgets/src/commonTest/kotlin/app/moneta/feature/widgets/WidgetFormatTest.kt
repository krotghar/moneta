package app.moneta.feature.widgets

import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val amd161400 = Money(161_40000, AMD)
private val amdMinus11190 = Money(-11_19000, AMD)
private val usd12349Half = Money(1_234_950, USD)
private val usd42 = Money(4_200, USD)

class WidgetFormatTest {
    @Test
    fun `WHEN amount has thousands EXPECT six-per-em space with word joiner`() {
        // Prepare
        val expected = "161 ⁠400 ֏"

        // Do
        val actual = widgetAmount(amd161400, hidden = false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount has thousands EXPECT no thin space`() {
        // Do
        val actual = widgetAmount(amd161400, hidden = false)

        // Check
        assertFalse(actual.contains(' '))
    }

    @Test
    fun `WHEN amount has minor units EXPECT rounding to whole units`() {
        // Prepare
        val expected = "12 ⁠350 $"

        // Do
        val actual = widgetAmount(usd12349Half, hidden = false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount is negative EXPECT minus sign U+2212`() {
        // Prepare
        val expected = "−11 ⁠190 ֏"

        // Do
        val actual = widgetAmount(amdMinus11190, hidden = false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amounts are hidden EXPECT dots and the currency sign`() {
        // Prepare
        val expected = "••• ֏"

        // Do
        val actual = widgetAmount(amd161400, hidden = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amounts are hidden in dollars EXPECT dots and the dollar sign`() {
        // Prepare
        val expected = "••• $"

        // Do
        val actual = widgetAmount(usd42, hidden = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN whole units are off EXPECT minor units kept and six-per-em space`() {
        // Prepare
        val expected = "1\u2006\u2060240,15\u00A0$"

        // Do
        val actual = widgetAmount(Money(124_015, USD), hidden = false, wholeUnits = false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN share is above zero but rounds to nothing EXPECT less than one percent`() {
        // Prepare
        val expected = "<1 %"

        // Do
        val actual = widgetPercent(0.004)

        // Check
        assertEquals(expected, actual)
    }
}
