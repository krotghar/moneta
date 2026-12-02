package app.moneytracker.feature.analytics.ui

import app.moneytracker.core.analytics.report.Delta
import app.moneytracker.core.designsystem.component.DeltaValue
import app.moneytracker.core.designsystem.format.AmountSign
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import kotlin.test.Test
import kotlin.test.assertEquals

private val amd = CurrencyCode("AMD")

class ReportFormatTest {

    @Test
    fun `WHEN a sum has kopecks EXPECT whole drams with the sign`() {
        // Prepare
        val expected = "28\u2009\u2060901\u00A0֏"

        // Do
        val actual = Money(2_890_050, amd).text()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a sum is negative EXPECT the minus kept`() {
        // Prepare
        val expected = "\u22121\u2009\u2060200\u2009\u2060000\u00A0֏"

        // Do
        val actual = Money(-120_000_000, amd).text()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a number is asked EXPECT no currency`() {
        // Prepare
        val expected = "+8\u2009\u2060700"

        // Do
        val actual = Money(870_000, amd).number(AmountSign.Explicit)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a negative sum goes to a chart EXPECT whole units rounded away from zero`() {
        // Prepare
        val expected = -1_201L

        // Do
        val actual = Money(-120_050, amd).whole()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a share rounds to zero EXPECT less than one percent`() {
        // Prepare
        val expected = "<1\u00A0%"

        // Do
        val actual = percentText(0.003)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a ratio is negative EXPECT the minus sign`() {
        // Prepare
        val expected = "\u22123\u00A0%"

        // Do
        val actual = signedPercentText(-0.031)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN months are counted EXPECT one decimal with a comma`() {
        // Prepare
        val expected = "1,6"

        // Do
        val actual = oneDecimal(1.64)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the base is zero EXPECT new`() {
        // Prepare
        val expected: DeltaValue = DeltaValue.New

        // Do
        val actual = Delta(Money(0, amd), Money(500_00, amd), Money(500_00, amd), null, isNew = true).toDeltaValue()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing changed EXPECT same`() {
        // Prepare
        val expected: DeltaValue = DeltaValue.Same

        // Do
        val actual = Delta(Money(500_00, amd), Money(500_00, amd), Money(0, amd), 0.0, isNew = false).toDeltaValue()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the sum grew EXPECT an upward change with the percent`() {
        // Prepare
        val expected: DeltaValue = DeltaValue.Change("+7\u2009\u2060300\u00A0֏ (+34\u00A0%)", up = true)

        // Do
        val actual = Delta(Money(2_160_000, amd), Money(2_890_000, amd), Money(730_000, amd), 0.338, isNew = false).toDeltaValue(withCurrency = true, withPercent = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the sum fell EXPECT a downward change`() {
        // Prepare
        val expected: DeltaValue = DeltaValue.Change("\u2212600", up = false)

        // Do
        val actual = Delta(Money(1_040_000, amd), Money(980_000, amd), Money(-60_000, amd), -0.06, isNew = false).toDeltaValue()

        // Check
        assertEquals(expected, actual)
    }
}
