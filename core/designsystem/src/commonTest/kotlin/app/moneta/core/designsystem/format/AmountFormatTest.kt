package app.moneta.core.designsystem.format

import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import kotlin.test.Test
import kotlin.test.assertEquals

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val JPY = CurrencyCode("JPY")
private val CHF = CurrencyCode("CHF")

private val amd18400 = Money(1_840_000, AMD)
private val amd1284 = Money(128_400, AMD)
private val amd18400and50 = Money(1_840_050, AMD)
private val usd500 = Money(50_000, USD)
private val usdMinus84 = Money(-8_420, USD)
private val usdSevenCents = Money(7, USD)
private val jpy1500 = Money(1_500, JPY)
private val chf1284650 = Money(128_465_000, CHF)
private val amdZero = Money(0, AMD)

class AmountFormatTest {

    @Test
    fun `WHEN AMD amount without minor units EXPECT minor units hidden and dram sign after no-break space`() {
        // Prepare
        val expected = "18\u2006\u2060400 ֏"

        // Do
        val actual = formatAmount(amd18400, AmountSign.None)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount has thousands EXPECT six-per-em space between groups and no-break space before sign`() {
        // Prepare
        val expected = "1" + "\u2006" + "\u2060" + "284" + "\u00A0" + "֏"

        // Do
        val actual = formatAmount(amd1284, AmountSign.None)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN AMD amount with minor units EXPECT comma and two digits`() {
        // Prepare
        val expected = "18\u2006\u2060400,50 ֏"

        // Do
        val actual = formatAmount(amd18400and50, AmountSign.None)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN USD round amount EXPECT two minor digits always shown`() {
        // Prepare
        val expected = "500,00 $"

        // Do
        val actual = formatAmount(usd500, AmountSign.None)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount below one major unit EXPECT leading zero`() {
        // Prepare
        val expected = "0,07 $"

        // Do
        val actual = formatAmount(usdSevenCents, AmountSign.None)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN currency is lari EXPECT its sign`() {
        // Prepare
        val expected = "12,50\u00A0₾"

        // Do
        val actual = formatAmount(Money(1_250, CurrencyCode("GEL")), AmountSign.None)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN currency without minor units EXPECT no decimal part`() {
        // Prepare
        val expected = "1\u2006\u2060500\u00A0¥"

        // Do
        val actual = formatAmount(jpy1500, AmountSign.None)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN currency without own sign EXPECT ISO code and thousands grouped`() {
        // Prepare
        val expected = "1\u2006\u2060284\u2006\u2060650,00 CHF"

        // Do
        val actual = formatAmount(chf1284650, AmountSign.None)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Minus sign EXPECT typographic minus before magnitude`() {
        // Prepare
        val expected = "−18\u2006\u2060400 ֏"

        // Do
        val actual = formatAmount(amd18400, AmountSign.Minus)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Plus sign EXPECT plus before magnitude`() {
        // Prepare
        val expected = "+18\u2006\u2060400 ֏"

        // Do
        val actual = formatAmount(amd18400, AmountSign.Plus)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Auto sign and negative amount EXPECT minus`() {
        // Prepare
        val expected = "−84,20 $"

        // Do
        val actual = formatAmount(usdMinus84, AmountSign.Auto)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Auto sign and positive amount EXPECT no sign`() {
        // Prepare
        val expected = "500,00 $"

        // Do
        val actual = formatAmount(usd500, AmountSign.Auto)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Explicit sign and positive amount EXPECT plus`() {
        // Prepare
        val expected = "+500,00 $"

        // Do
        val actual = formatAmount(usd500, AmountSign.Explicit)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Explicit sign and negative amount EXPECT minus`() {
        // Prepare
        val expected = "−84,20 $"

        // Do
        val actual = formatAmount(usdMinus84, AmountSign.Explicit)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Explicit sign and zero EXPECT no sign`() {
        // Prepare
        val expected = "0 ֏"

        // Do
        val actual = formatAmount(amdZero, AmountSign.Explicit)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Long MIN_VALUE with Auto sign EXPECT full magnitude with minus`() {
        // Prepare
        val expected = "−92\u2006\u2060233\u2006\u2060720\u2006\u2060368\u2006\u2060547\u2006\u2060758,08 $"

        // Do
        val actual = formatAmount(Long.MIN_VALUE, USD, AmountSign.Auto)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN whole units requested and fraction is 49 EXPECT rounded down without minor units`() {
        // Prepare
        val expected = "500\u00A0$"

        // Do
        val actual = formatAmount(Money(50_049, USD), AmountSign.Auto, wholeUnits = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN whole units requested and fraction is 50 EXPECT rounded up without minor units`() {
        // Prepare
        val expected = "501\u00A0$"

        // Do
        val actual = formatAmount(Money(50_050, USD), AmountSign.Auto, wholeUnits = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN whole units requested for negative amount with fraction 50 EXPECT rounded away from zero`() {
        // Prepare
        val expected = "\u22121\u00A0$"

        // Do
        val actual = formatAmount(Money(-50, USD), AmountSign.Auto, wholeUnits = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN whole units requested for negative amount with fraction 49 EXPECT zero without sign`() {
        // Prepare
        val expected = "0\u00A0$"

        // Do
        val actual = formatAmount(Money(-49, USD), AmountSign.Auto, wholeUnits = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN formatted amount goes to input field EXPECT six-per-em space between groups`() {
        // Prepare
        val expected = "18\u2006400\u00A0֏"

        // Do
        val actual = toInputAmountText(formatAmount(amd18400, AmountSign.None))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an estimate crosses the rounding bounds EXPECT a coarser step above each`() {
        // Prepare
        val expected = listOf("≈ 99", "≈ 100", "≈ 1 000", "≈ 100 000", "≈ 1 000 000", "≈ 1 010 000")

        // Do
        val actual = listOf(99L, 104L, 1_049L, 100_499L, 1_004_999L, 1_005_000L)
            .map { nearNumber(Money(it * 100, CurrencyCode("AMD"))).replace("\u00A0", " ").replace(THOUSANDS_SEPARATOR, " ") }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a negative estimate is formatted EXPECT the sign after ≈ and the currency`() {
        // Prepare
        val expected = "≈\u00A0−12\u00A0300\u00A0֏".replace("12\u00A0", "12$THOUSANDS_SEPARATOR")

        // Do
        val actual = nearAmount(Money(-1_234_500, CurrencyCode("AMD")))

        // Check
        assertEquals(expected, actual)
    }
}
