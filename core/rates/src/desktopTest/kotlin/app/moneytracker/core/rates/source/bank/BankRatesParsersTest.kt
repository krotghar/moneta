package app.moneytracker.core.rates.source.bank

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.rate.Bank
import app.moneytracker.core.model.rate.BankRateType
import app.moneytracker.core.rates.source.RatesSourceException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private val USD = CurrencyCode("USD")
private val GEL = CurrencyCode("GEL")
private val RUB = CurrencyCode("RUB")
private val KZT = CurrencyCode("KZT")

/** A row like the page's map of bank cards (`{name, code, branches}`), keyed by the same slugs as the rates map. */
private const val BANK_CARDS_ROW_FIRST = """<script>self.__next_f.push([1,"fff00:{\"aydi-bank\":{\"name\":\"ID\"},""" +
    """\"konvers-bank\":{\"name\":\"Converse\"},\"mellat-bank\":{\"name\":\"Mellat\"},\"ardshinbank\":{\"name\":\"Ardshin\"}}\n"])</script>"""

private fun fixture(name: String): String =
    BankRatesParsersTest::class.java.getResource("/bank-rates/$name")!!.readText()

/**
 * Fixtures are synthetic: the shape of the responses with real rates of 01.12.2026, only the fields the parsers read.
 * The rate.am one has two data chunks with a row split between them, a ruble rate in place of the dollar card rate
 * (Converse), a bank of zeros (Mellat), empty cells, a cross rate and rows that are not JSON objects.
 */
class BankRatesParsersTest {

    @Test
    fun `WHEN Ardshinbank response parsed EXPECT cash and non-cash rates with RUR read as RUB`() {
        // Prepare
        val json = fixture("ardshin.json")
        val expected = listOf(
            FetchedBankRate(Bank.ARDSHINBANK, BankRateType.CASH, USD, FixedDecimal.parse("357.5"), FixedDecimal.parse("362")),
            FetchedBankRate(Bank.ARDSHINBANK, BankRateType.CASH, RUB, FixedDecimal.parse("4.14"), FixedDecimal.parse("4.47")),
            FetchedBankRate(Bank.ARDSHINBANK, BankRateType.NONCASH, USD, FixedDecimal.parse("358"), FixedDecimal.parse("362.5")),
            FetchedBankRate(Bank.ARDSHINBANK, BankRateType.NONCASH, RUB, FixedDecimal.parse("4.18"), FixedDecimal.parse("4.52")),
            FetchedBankRate(Bank.ARDSHINBANK, BankRateType.NONCASH, GEL, FixedDecimal.parse("135"), FixedDecimal.parse("144")),
            FetchedBankRate(Bank.ARDSHINBANK, BankRateType.NONCASH, KZT, FixedDecimal.parse("0.75"), FixedDecimal.parse("0.83")),
        )

        // Do
        val actual = ArdshinbankParser.parse(json)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN ACBA response parsed EXPECT non-cash card and cash rates without empty cells`() {
        // Prepare
        val json = fixture("acba.json")
        val expected = listOf(
            FetchedBankRate(Bank.ACBA, BankRateType.NONCASH, USD, FixedDecimal.parse("357.5"), FixedDecimal.parse("362.5")),
            FetchedBankRate(Bank.ACBA, BankRateType.CARD, USD, FixedDecimal.parse("357.5"), FixedDecimal.parse("362.5")),
            FetchedBankRate(Bank.ACBA, BankRateType.CASH, USD, FixedDecimal.parse("357.5"), FixedDecimal.parse("362")),
            FetchedBankRate(Bank.ACBA, BankRateType.NONCASH, RUB, FixedDecimal.parse("4.28"), FixedDecimal.parse("4.48")),
            FetchedBankRate(Bank.ACBA, BankRateType.CARD, RUB, FixedDecimal.parse("4.15"), FixedDecimal.parse("4.48")),
            FetchedBankRate(Bank.ACBA, BankRateType.CASH, RUB, FixedDecimal.parse("4.15"), FixedDecimal.parse("4.41")),
            FetchedBankRate(Bank.ACBA, BankRateType.NONCASH, GEL, FixedDecimal.parse("136"), FixedDecimal.parse("146")),
            FetchedBankRate(Bank.ACBA, BankRateType.CASH, GEL, FixedDecimal.parse("136"), FixedDecimal.parse("146")),
        )

        // Do
        val actual = AcbaParser.parse(json)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rate_am page parsed EXPECT rates of requested banks without empty, zero and cross rates`() {
        // Prepare
        val html = fixture("rateam-banks.html")
        val expected = listOf(
            FetchedBankRate(Bank.IDBANK, BankRateType.NONCASH, USD, FixedDecimal.parse("358"), FixedDecimal.parse("362.5")),
            FetchedBankRate(Bank.IDBANK, BankRateType.CARD, USD, FixedDecimal.parse("356"), FixedDecimal.parse("364.5")),
            FetchedBankRate(Bank.IDBANK, BankRateType.CASH, USD, FixedDecimal.parse("358"), FixedDecimal.parse("362.5")),
            FetchedBankRate(Bank.IDBANK, BankRateType.CASH, GEL, FixedDecimal.parse("135"), FixedDecimal.parse("143")),
            FetchedBankRate(Bank.IDBANK, BankRateType.NONCASH, GEL, FixedDecimal.parse("135"), FixedDecimal.parse("143")),
            FetchedBankRate(Bank.CONVERSE, BankRateType.CARD, USD, FixedDecimal.parse("79.16"), FixedDecimal.parse("85.68")),
            FetchedBankRate(Bank.CONVERSE, BankRateType.NONCASH, USD, FixedDecimal.parse("358.50"), FixedDecimal.parse("362.50")),
            FetchedBankRate(Bank.CONVERSE, BankRateType.CASH, USD, FixedDecimal.parse("358"), FixedDecimal.parse("362")),
        )

        // Do
        val actual = RateAmParser.parse(html, setOf(Bank.IDBANK, Bank.CONVERSE, Bank.MELLAT))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rate_am page parsed for one bank EXPECT only that bank`() {
        // Prepare
        val html = fixture("rateam-banks.html")
        val expected = listOf(
            FetchedBankRate(Bank.ARDSHINBANK, BankRateType.CASH, USD, FixedDecimal.parse("357.5"), FixedDecimal.parse("362")),
            FetchedBankRate(Bank.ARDSHINBANK, BankRateType.NONCASH, USD, FixedDecimal.parse("358"), FixedDecimal.parse("362.5")),
            FetchedBankRate(Bank.ARDSHINBANK, BankRateType.NONCASH, RUB, FixedDecimal.parse("4.27"), FixedDecimal.parse("4.57")),
        )

        // Do
        val actual = RateAmParser.parse(html, setOf(Bank.ARDSHINBANK))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another map keyed by bank slugs comes first EXPECT rates still found`() {
        // Prepare
        val html = BANK_CARDS_ROW_FIRST + fixture("rateam-banks.html")
        val expected = listOf(
            FetchedBankRate(Bank.IDBANK, BankRateType.CARD, USD, FixedDecimal.parse("356"), FixedDecimal.parse("364.5")),
        )

        // Do
        val actual = RateAmParser.parse(html, setOf(Bank.IDBANK)).filter { it.currency == USD && it.type == BankRateType.CARD }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rate_am page has no data scripts EXPECT source exception`() {
        // Prepare
        val html = "<html><body>Maintenance</body></html>"

        // Do / Check
        assertFailsWith<RatesSourceException> { RateAmParser.parse(html, setOf(Bank.IDBANK)) }
    }

    @Test
    fun `WHEN ACBA response has no data EXPECT source exception`() {
        // Prepare
        val json = """{"message":"error"}"""

        // Do / Check
        assertFailsWith<RatesSourceException> { AcbaParser.parse(json) }
    }

    @Test
    fun `WHEN Ardshinbank response has no rate lists EXPECT source exception`() {
        // Prepare
        val json = """{"data":{"currencies":{}}}"""

        // Do / Check
        assertFailsWith<RatesSourceException> { ArdshinbankParser.parse(json) }
    }
}
