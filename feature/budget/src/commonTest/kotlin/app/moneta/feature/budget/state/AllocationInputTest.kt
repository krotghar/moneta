package app.moneta.feature.budget.state

import app.moneta.core.model.common.DomainException
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private const val SEP = "\u2006\u2060"
private const val MAX_MINOR = 99_999_999_999_900L

/** Typed, copied from a sheet or from moneta itself. */
private val SPACES = listOf(" ", "\u00A0", "\u2009", "\u202F", "\u2006", SEP)

private fun withEverySpace(text: String): List<String> = SPACES.map { text.replace(" ", it) }

class AllocationInputTest {

    @Test
    fun `WHEN plain number typed EXPECT it is set`() {
        // Prepare
        val texts = listOf(
            "45000", "45 000,50", "45000.5", "45\u00A0000 \u058F", "45\u2006\u2060000", "45\u202F000\u00A0$", "0045", "0",
        )
        val expected = listOf<AllocationInput?>(
            AllocationInput.Set(4_500_000), AllocationInput.Set(4_500_050), AllocationInput.Set(4_500_050),
            AllocationInput.Set(4_500_000), AllocationInput.Set(4_500_000), AllocationInput.Set(4_500_000),
            AllocationInput.Set(4_500), AllocationInput.Set(0),
        )

        // Do
        val actual = texts.map { AllocationInput.parse(it, 2) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN text starts with a plus or a minus EXPECT an addition of the whole expression`() {
        // Prepare
        val texts = listOf("+5000", "+30000/2", "-5000", "\u22125000", "\u20135000", "-5000+100", "+5000-1000")
        val expected = listOf<AllocationInput?>(
            AllocationInput.Add(500_000), AllocationInput.Add(1_500_000), AllocationInput.Add(-500_000),
            AllocationInput.Add(-500_000), AllocationInput.Add(-500_000), AllocationInput.Add(-490_000),
            AllocationInput.Add(400_000),
        )

        // Do
        val actual = texts.map { AllocationInput.parse(it, 2) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expression typed EXPECT multiplication and division done first`() {
        // Prepare
        val texts = listOf("30000/2", "30000\u00F72", "10000+5000*2", "10000+5000\u00D72", "0-5000", "100/3*3", "10*2,5-30")
        val expected = listOf<AllocationInput?>(
            AllocationInput.Set(1_500_000), AllocationInput.Set(1_500_000), AllocationInput.Set(2_000_000),
            AllocationInput.Set(2_000_000), AllocationInput.Set(-500_000), AllocationInput.Set(10_000),
            AllocationInput.Set(-500),
        )

        // Do
        val actual = texts.map { AllocationInput.parse(it, 2) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN text empty EXPECT zero set`() {
        // Prepare
        val expected = listOf<AllocationInput?>(AllocationInput.Set(0), AllocationInput.Set(0))

        // Do
        val actual = listOf("", "  ").map { AllocationInput.parse(it, 2) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN division leaves a remainder EXPECT one rounding half away from zero`() {
        // Prepare
        val texts = listOf("100000/3", "-100000/3", "0-100000/3", "0,01/2", "0-0,01/2", "200000/3", "100/3+100/3+100/3")
        val expected = listOf<AllocationInput?>(
            AllocationInput.Set(3_333_333), AllocationInput.Add(-3_333_333), AllocationInput.Set(-3_333_333),
            AllocationInput.Set(1), AllocationInput.Set(-1), AllocationInput.Set(6_666_667), AllocationInput.Set(10_000),
        )

        // Do
        val actual = texts.map { AllocationInput.parse(it, 2) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN currency has no minor units EXPECT whole numbers only`() {
        // Prepare
        val expected = listOf(AllocationInput.Set(45_000), AllocationInput.Set(33_333), null, null)

        // Do
        val actual = listOf("45000", "100000/3", "45,5", "45.0").map { AllocationInput.parse(it, 0) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN text is not an amount EXPECT null`() {
        // Prepare
        val texts = listOf(
            "5000/0", "5000/(1)", "1/0+1", "5000+", "+", "-", "/2", "*5000", "abc", "45,005", "45.000", "45,000",
            "45,", ",5", "4,5,6", "+-5", "--5", "5*-1", "5**2", "1234567890123", "999999999999,01",
            "999999999999+1", "999999*9999999", "1+".repeat(32) + "1",
        )
        val expected = texts.map { null }

        // Do
        val actual = texts.map { AllocationInput.parse(it, 2) }

        // Check
        assertEquals<List<AllocationInput?>>(expected, actual)
    }

    @Test
    fun `WHEN spaces of any kind split thousands EXPECT the amount accepted`() {
        // Prepare
        val texts = listOf("45 000", "1 234 567,50", "+5 000", "30 000 / 2", " 45 000 \u058F\n").flatMap(::withEverySpace)
        val expected = listOf<AllocationInput?>(
            AllocationInput.Set(4_500_000), AllocationInput.Set(123_456_750), AllocationInput.Add(500_000),
            AllocationInput.Set(1_500_000), AllocationInput.Set(4_500_000),
        ).flatMap { input -> SPACES.map { input } }

        // Do
        val actual = texts.map { AllocationInput.parse(it, 2) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN numbers would be glued across a space or a line EXPECT not an amount`() {
        // Prepare
        val texts = listOf("11000 12000", "45 00", "4500 000", "0045 000", "45  000", "45 000,5 0")
            .flatMap(::withEverySpace) + listOf(
            "11000\n12000", "11000\r\n12000", "11000\t12000", "11 000\n120 000", "11 000\t120 000", "45\n000", "45\t000",
            "11 000 \u058F 120 000 \u058F", "11 000\u00A0\u058F\n120 000\u00A0\u058F", "45\u058F000", "+5 000\n3 000",
            "11000\n+5000",
        )
        val expected = texts.map { null }

        // Do
        val actual = texts.map { AllocationInput.parse(it, 2) }

        // Check
        assertEquals<List<AllocationInput?>>(expected, actual)
    }

    @Test
    fun `WHEN amount is at the limit EXPECT it is accepted`() {
        // Prepare
        val expected = listOf<AllocationInput?>(AllocationInput.Set(MAX_MINOR), AllocationInput.Add(-MAX_MINOR))

        // Do
        val actual = listOf("999999999999", "-999999999999").map { AllocationInput.parse(it, 2) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN field seeded with any amount EXPECT parsing the seed sets that amount`() {
        // Prepare
        val amounts = listOf(0L, 1L, 50L, 500_000L, 500_050L, -1L, -500_000L, -1_234_567L, MAX_MINOR, -MAX_MINOR)
        val expected = amounts.map { AllocationInput.Set(it) }

        // Do
        val actual = amounts.map { AllocationInput.parse(AllocateEditor.seed(Money(it, AMD), 2), 2) }

        // Check
        assertEquals<List<AllocationInput?>>(expected, actual)
    }

    @Test
    fun `WHEN field seeded with a negative amount EXPECT zero minus the amount`() {
        // Prepare
        val expected = "0-5000"

        // Do
        val actual = AllocateEditor.seed(Money(-500_000, AMD), 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN set written over an amount EXPECT the typed amount`() {
        // Prepare
        val expected = Money(100, AMD)

        // Do
        val actual = AllocationInput.Set(100).over(Money(700, USD), AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN addition written EXPECT it is added to the current amount`() {
        // Prepare
        val expected = listOf(Money(800, AMD), Money(-200, AMD), Money(100, AMD))

        // Do
        val actual = listOf(
            AllocationInput.Add(100).over(Money(700, AMD), AMD),
            AllocationInput.Add(-900).over(Money(700, AMD), AMD),
            AllocationInput.Add(100).over(null, AMD),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN addition written over another currency EXPECT conflict`() {
        // Prepare
        val input = AllocationInput.Add(100)

        // Do
        val action = { input.over(Money(700, USD), AMD) }

        // Check
        assertFailsWith<DomainException.Conflict> { action() }
    }

    @Test
    fun `WHEN addition goes past the limit EXPECT invalid input`() {
        // Prepare
        val input = AllocationInput.Add(-1)

        // Do
        val action = { input.over(Money(-MAX_MINOR, AMD), AMD) }

        // Check
        assertFailsWith<DomainException.InvalidInput> { action() }
    }

    @Test
    fun `WHEN change typed EXPECT preview with the current amount and the result`() {
        // Prepare
        val current = Money(4_500_000, AMD)
        val expected = listOf(
            "45${SEP}000 \u2212 5${SEP}000 = 40${SEP}000",
            "45${SEP}000 + 30${SEP}000 / 2 = 60${SEP}000",
            "30${SEP}000 / 2 = 15${SEP}000",
            "2 \u00D7 1,5 = 3",
            "0 \u2212 5${SEP}000 = \u22125${SEP}000",
        )

        // Do
        val actual = listOf("-5000", "+30000/2", "30 000/2", "2*1.5", "0-5000").map { allocationPreview(it, current, 2) }

        // Check
        assertEquals<List<String?>>(expected, actual)
    }

    @Test
    fun `WHEN plain number or not an amount typed EXPECT no preview`() {
        // Prepare
        val current = Money(MAX_MINOR, AMD)
        val expected = listOf<String?>(null, null, null, null, null)

        // Do
        val actual = listOf("45 000,50", "", "abc", "5000+", "+1").map { allocationPreview(it, current, 2) }

        // Check
        assertEquals(expected, actual)
    }
}
