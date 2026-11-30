package app.moneytracker.core.rates

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.rate.ExchangeRate
import app.moneytracker.core.model.rate.ExchangeRateId
import app.moneytracker.core.model.rate.RateSource
import app.moneytracker.core.rates.fake.FAKE_META
import app.moneytracker.core.rates.fake.FakeExchangeRateRepository
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val EUR = CurrencyCode("EUR")
private val JPY = CurrencyCode("JPY")
private val KWD = CurrencyCode("KWD")
private val fri = LocalDate(2030, 5, 17)
private val sun = LocalDate(2030, 5, 19)
private val mon = LocalDate(2030, 5, 20)

private val usdFri = ExchangeRate(ExchangeRateId(Uuid.fromLongs(0, 1)), fri, USD, AMD, FixedDecimal.parse("400.12"), RateSource.CBA, FAKE_META)
private val usdMon = ExchangeRate(ExchangeRateId(Uuid.fromLongs(0, 2)), mon, USD, AMD, FixedDecimal.parse("401"), RateSource.CBA, FAKE_META)
private val eurFri = ExchangeRate(ExchangeRateId(Uuid.fromLongs(0, 3)), fri, EUR, AMD, FixedDecimal.parse("433.33"), RateSource.CBA, FAKE_META)
private val jpyFri = ExchangeRate(ExchangeRateId(Uuid.fromLongs(0, 4)), fri, JPY, AMD, FixedDecimal.parse("2.5678"), RateSource.CBA, FAKE_META)
private val kwdFri = ExchangeRate(ExchangeRateId(Uuid.fromLongs(0, 5)), fri, KWD, AMD, FixedDecimal.parse("1300"), RateSource.MANUAL, FAKE_META)
private val allRates = listOf(usdFri, usdMon, eurFri, jpyFri, kwdFri)

class RateConverterTest {

    @Test
    fun `WHEN converting to AMD on Sunday EXPECT Friday rate used`() = runTest {
        // Prepare
        val converter = RepositoryRateConverter(FakeExchangeRateRepository(allRates))
        val expected = Conversion.Converted(Money(4_001_200, AMD), listOf(usdFri))

        // Do
        val actual = converter.convert(Money(10_000, USD), AMD, sun)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN converting from AMD EXPECT division by rate rounded half away from zero`() = runTest {
        // Prepare
        val converter = RepositoryRateConverter(FakeExchangeRateRepository(allRates))
        // 1000.00 AMD / 401 = 2.4937... USD
        val expected = Conversion.Converted(Money(-249, USD), listOf(usdMon))

        // Do
        val actual = converter.convert(Money(-100_000, AMD), USD, mon)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN converting between two foreign currencies EXPECT one exact cross step through AMD`() = runTest {
        // Prepare
        val converter = RepositoryRateConverter(FakeExchangeRateRepository(allRates))
        // 1 000 000.00 EUR * 433.33 / 400.12 = 1 083 000.0999... USD
        val expected = Conversion.Converted(Money(108_300_010, USD), listOf(eurFri, usdFri))

        // Do
        val actual = converter.convert(Money(100_000_000, EUR), USD, fri)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN currencies have different minor digits EXPECT digits scaled`() = runTest {
        // Prepare
        val converter = RepositoryRateConverter(FakeExchangeRateRepository(allRates))
        // 1234 JPY * 2.5678 / 1300 = 2.437 KWD (3 digits)
        val expected = Conversion.Converted(Money(2_437, KWD), listOf(jpyFri, kwdFri))

        // Do
        val actual = converter.convert(Money(1_234, JPY), KWD, fri)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no rate on or before date EXPECT missing rate for that currency`() = runTest {
        // Prepare
        val converter = RepositoryRateConverter(FakeExchangeRateRepository(allRates))
        val expected = Conversion.MissingRate(EUR, LocalDate(2030, 5, 1))

        // Do
        val actual = converter.convert(Money(100, EUR), AMD, LocalDate(2030, 5, 1))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN preloaded table converts on Sunday EXPECT same result as repository converter`() = runTest {
        // Prepare
        val converter = RepositoryRateConverter(FakeExchangeRateRepository(allRates))
        val expected = converter.convert(Money(10_000, USD), EUR, sun)

        // Do
        val actual = converter.table(setOf(USD, EUR, AMD), mon).convert(Money(10_000, USD), EUR, sun)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN result is exactly half or past half EXPECT rounded away from zero for both signs`() = runTest {
        // Prepare
        val usdAt2 = usdFri.copy(rate = FixedDecimal.parse("2"))
        val converter = RepositoryRateConverter(FakeExchangeRateRepository(listOf(usdAt2)))
        val expected = listOf(Money(1, USD), Money(-1, USD), Money(-2, USD))

        // Do
        // 0.01 AMD / 2 = 0.005 USD; -0.03 AMD / 2 = -0.015 USD
        val actual = listOf(Money(1, AMD), Money(-1, AMD), Money(-3, AMD)).map { amount ->
            (converter.convert(amount, USD, fri) as Conversion.Converted).result
        }

        // Check
        assertEquals(expected, actual)
    }
}
