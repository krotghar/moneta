package app.moneta.feature.operations.entry.logic

import app.moneta.core.model.money.CurrencyCode
import kotlin.test.Test
import kotlin.test.assertEquals

class AmountParseTest {

    private val dram = CurrencyCode("AMD")
    private val ruble = CurrencyCode("RUB")

    private fun minor(text: String, minorDigits: Int = 2, currency: CurrencyCode = dram): AmountResult? =
        AmountExpression.parse(text, minorDigits, currency)?.evaluate(minorDigits)

    @Test
    fun `WHEN text has spaces of any kind and the sign of the account EXPECT the amount read`() {
        // Prepare
        val expected = List<AmountResult?>(6) { AmountResult.Value(123_456_700) }

        // Do
        val actual = listOf(
            "1234567", " 1 234 567 ", "1\u2006\u2060234\u2006\u2060567\u00A0֏", "1\u2009234\u2009567 ֏", "1\u202F234\u202F567",
        ).map { minor(it) } + minor("1\u00A0234\u00A0567₽", currency = ruble)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN fraction is after a comma or a dot EXPECT the same amount`() {
        // Prepare
        val expected = listOf<AmountResult?>(AmountResult.Value(1_250), AmountResult.Value(1_250), AmountResult.Value(1_205))

        // Do
        val actual = listOf("12,5", "12.50", "12.05").map { minor(it) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN numbers are added and subtracted EXPECT the result with any minus sign`() {
        // Prepare
        val expected = List<AmountResult?>(3) { AmountResult.Value(51_500) }

        // Do
        val actual = listOf("500+20-5", "500 + 20 – 5", "500+20−5").map { minor(it) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN text cannot be read exactly EXPECT nothing instead of a guess`() {
        // Prepare
        val texts = listOf(
            "1,234", "1.234", "1.234,56", "12,", ",5", "+500", "-5", "500+", "500+-5", "abc", "12a", "500*2", "$500", "1500 USD", "11000\t12000", "11000\n12000", "11000 12000", "500\n300", "1500 $", "1500₽", "1500֏֏", "1234567890123", "$",
        )
        val expected = emptyList<String>()

        // Do
        val actual = texts.filter { AmountExpression.parse(it, 2, dram) != null }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN text is empty, zero or comes to less EXPECT no value`() {
        // Prepare
        val expected = listOf<AmountResult?>(AmountResult.Empty, AmountResult.Empty, AmountResult.NotPositive, AmountResult.NotPositive, AmountResult.NotPositive)

        // Do
        val actual = listOf("", "  ", "0", "0,00", "5-10").map { minor(it) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN currency has no fraction or three digits of it EXPECT the text read by its rule`() {
        // Prepare
        val expected = listOf(AmountResult.Value(1_500), null, AmountResult.Value(1_234))

        // Do
        val actual = listOf(minor("1500", 0), minor("1500,0", 0), minor("1,234", 3))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN stored amount is typed back unchanged EXPECT the same amount`() {
        // Prepare
        val expected = listOf<AmountResult?>(AmountResult.Value(150_000), AmountResult.Value(1_234_567), AmountResult.Value(5))

        // Do
        val actual = listOf(150_000L, 1_234_567L, 5L).map { minor(AmountExpression.ofMinor(it, 2).operands.single()) }

        // Check
        assertEquals(expected, actual)
    }
}
