package app.moneytracker.core.designsystem.component

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import kotlin.test.Test
import kotlin.test.assertEquals

private val AMD = CurrencyCode("AMD")

private val amd193750and40 = Money(19_375_040, AMD)
private val amd193750and50 = Money(19_375_050, AMD)

class SecondaryAmountTextTest {

    @Test
    fun `WHEN approx prefix EXPECT amount without minor units rounded half away from zero`() {
        // Prepare
        val expected = "≈ 193\u2009\u2060751\u00A0֏"

        // Do
        val actual = secondaryAmountText(amd193750and50, "≈")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN arrow prefix EXPECT exact amount with minor units`() {
        // Prepare
        val expected = "→ 193\u2009\u2060750,40\u00A0֏"

        // Do
        val actual = secondaryAmountText(amd193750and40, "→")

        // Check
        assertEquals(expected, actual)
    }
}
