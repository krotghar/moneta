package app.moneta.core.rates.internal

import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.rate.ExchangeRate
import app.moneta.core.model.rate.ExchangeRateId
import app.moneta.core.model.rate.RateSource
import app.moneta.core.rates.RatesCalendar.AMD
import app.moneta.core.rates.ServerOfficialRate
import app.moneta.core.rates.fake.FAKE_META
import app.moneta.core.rates.fake.FakeBankRateRepository
import app.moneta.core.rates.fake.FakeExchangeRateRepository
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val USD = CurrencyCode("USD")
private val EUR = CurrencyCode("EUR")
private val dec1 = LocalDate(2026, 12, 1)

class DefaultServerRatesWriterTest {

    private fun stored(source: RateSource, currency: CurrencyCode, rate: String) =
        ExchangeRate(ExchangeRateId(Uuid.random()), dec1, currency, AMD, FixedDecimal.parse(rate), source, FAKE_META)

    @Test
    fun `WHEN server sends official rates EXPECT manual kept and market replaced`() = runTest {
        // Prepare
        val repository = FakeExchangeRateRepository(listOf(stored(RateSource.MANUAL, USD, "400"), stored(RateSource.MARKET, EUR, "420")))
        val writer = DefaultServerRatesWriter(RateStore(repository), FakeBankRateRepository())
        val expected = setOf(Triple(USD, FixedDecimal.parse("400"), RateSource.MANUAL), Triple(EUR, FixedDecimal.parse("425"), RateSource.CBA))

        // Do
        writer.writeOfficial(
            listOf(
                ServerOfficialRate(dec1, USD, FixedDecimal.parse("390"), market = false),
                ServerOfficialRate(dec1, EUR, FixedDecimal.parse("425"), market = false),
            ),
        )
        val actual = repository.rates.value.map { Triple(it.base, it.rate, it.source) }.toSet()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN server sends market rate over official EXPECT official kept`() = runTest {
        // Prepare
        val repository = FakeExchangeRateRepository(listOf(stored(RateSource.CBA, USD, "390")))
        val writer = DefaultServerRatesWriter(RateStore(repository), FakeBankRateRepository())
        val expected = listOf(RateSource.CBA to FixedDecimal.parse("390"))

        // Do
        writer.writeOfficial(listOf(ServerOfficialRate(dec1, USD, FixedDecimal.parse("391"), market = true)))
        val actual = repository.rates.value.map { it.source to it.rate }

        // Check
        assertEquals(expected, actual)
    }
}

class DefaultServerRatesWriterBankTest {
    private fun row(currency: String, buy: String) = app.moneta.core.model.rate.BankRate(
        dec1, app.moneta.core.model.rate.Bank.ACBA, app.moneta.core.model.rate.BankRateType.CASH, CurrencyCode(currency),
        FixedDecimal.parse(buy), null, kotlin.time.Instant.fromEpochMilliseconds(1),
    )

    @Test
    fun `WHEN server sends one changed currency of a bank day EXPECT other currencies of that day kept`() = runTest {
        // Prepare
        val bankRates = FakeBankRateRepository(listOf(row("USD", "390"), row("EUR", "420")))
        val writer = DefaultServerRatesWriter(RateStore(FakeExchangeRateRepository()), bankRates)
        val expected = setOf("USD" to FixedDecimal.parse("391"), "EUR" to FixedDecimal.parse("420"))

        // Do
        writer.writeBank(listOf(row("USD", "391")))
        val actual = bankRates.snapshot(app.moneta.core.model.rate.Bank.ACBA, dec1).map { it.currency.value to it.buy }.toSet()

        // Check
        assertEquals(expected, actual)
    }
}
