package app.moneytracker.core.rates.internal

import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.account.PaymentSystem
import app.moneytracker.core.model.common.DomainException
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.ConversionSource
import app.moneytracker.core.model.rate.Bank
import app.moneytracker.core.model.rate.BankRate
import app.moneytracker.core.model.rate.BankRateType
import app.moneytracker.core.model.rate.ExchangeRate
import app.moneytracker.core.model.rate.ExchangeRateId
import app.moneytracker.core.model.rate.ExchangeRateInput
import app.moneytracker.core.model.rate.RateSource
import app.moneytracker.core.rates.HistoryProgress
import app.moneytracker.core.rates.HistoryResult
import app.moneytracker.core.rates.Prefill
import app.moneytracker.core.rates.PrefillDirection
import app.moneytracker.core.rates.PrefillResult
import app.moneytracker.core.rates.RatesHistoryLoader
import app.moneytracker.core.rates.fake.FAKE_META
import app.moneytracker.core.rates.fake.FakeAccountRepository
import app.moneytracker.core.rates.fake.FakeBankRateRepository
import app.moneytracker.core.rates.fake.FakeExchangeRateRepository
import app.moneytracker.core.rates.source.FetchedRate
import app.moneytracker.core.rates.source.MarketRatesSource
import app.moneytracker.core.rates.source.RatesSourceException
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val GEL = CurrencyCode("GEL")
private val EUR = CurrencyCode("EUR")
private val AED = CurrencyCode("AED")

private val nov20 = LocalDate(2026, 11, 20)
private val nov22 = LocalDate(2026, 11, 22)
private val nov25 = LocalDate(2026, 11, 25)
private val nov30 = LocalDate(2026, 11, 30)
private val dec1 = LocalDate(2026, 12, 1)
private val dec3 = LocalDate(2026, 12, 3)

// 08:00 UTC is 12:00 in Yerevan, the same calendar day.
private val dec1Noon = Instant.parse("2026-12-01T08:00:00Z")

private val acbaVisa = Account(
    id = AccountId(Uuid.fromLongs(0, 1)),
    name = "ACBA Visa",
    type = AccountType.CARD,
    currency = AMD,
    inBudget = true,
    archived = false,
    startBalance = Money(0, AMD),
    startDate = LocalDate(2026, 1, 1),
    loanTerms = null,
    externalRef = null,
    meta = FAKE_META,
    rateBank = Bank.ACBA,
    paymentSystem = PaymentSystem.VISA,
)
private val acbaMastercard = acbaVisa.copy(id = AccountId(Uuid.fromLongs(0, 2)), paymentSystem = PaymentSystem.MASTERCARD)
private val inecoCard = acbaVisa.copy(id = AccountId(Uuid.fromLongs(0, 3)), rateBank = Bank.INECOBANK, paymentSystem = null)
private val amdWithoutBank = acbaVisa.copy(id = AccountId(Uuid.fromLongs(0, 4)), rateBank = null, paymentSystem = null)
private val usdCardWithBank = acbaVisa.copy(id = AccountId(Uuid.fromLongs(0, 5)), currency = USD, startBalance = Money(0, USD))

private val usdNov20 = ExchangeRate(
    ExchangeRateId(Uuid.fromLongs(1, 1)),
    nov20,
    USD,
    AMD,
    FixedDecimal.parse("365"),
    RateSource.CBA,
    FAKE_META,
)
private val usdNov30 = ExchangeRate(
    ExchangeRateId(Uuid.fromLongs(1, 2)),
    nov30,
    USD,
    AMD,
    FixedDecimal.parse("360.04"),
    RateSource.CBA,
    FAKE_META,
)
private val gelNov30 = ExchangeRate(
    ExchangeRateId(Uuid.fromLongs(1, 3)),
    nov30,
    GEL,
    AMD,
    FixedDecimal.parse("138.98"),
    RateSource.CBA,
    FAKE_META,
)
private val aedMarketDec1 = ExchangeRate(
    ExchangeRateId(Uuid.fromLongs(1, 4)),
    dec1,
    AED,
    AMD,
    FixedDecimal.parse("98.02"),
    RateSource.MARKET,
    FAKE_META,
)

private val acbaCardDec1 = BankRate(
    dec1,
    Bank.ACBA,
    BankRateType.CARD,
    USD,
    FixedDecimal.parse("357.5"),
    FixedDecimal.parse("362.5"),
    dec1Noon,
)
private val acbaNonCashDec1 = acbaCardDec1.copy(type = BankRateType.NONCASH, sell = FixedDecimal.parse("362"))
private val acbaCardNov25 = acbaCardDec1.copy(date = nov25, buy = FixedDecimal.parse("356"), sell = FixedDecimal.parse("361"))
private val inecoNonCashDec1 = BankRate(
    dec1,
    Bank.INECOBANK,
    BankRateType.NONCASH,
    USD,
    FixedDecimal.parse("358"),
    null,
    dec1Noon,
)
private val inecoCashDec1 = inecoNonCashDec1.copy(type = BankRateType.CASH, buy = FixedDecimal.parse("359"), sell = FixedDecimal.parse("361"))

private val usd25 = Money(2_500, USD)
private val gel100 = Money(10_000, GEL)
private val eur50 = Money(5_000, EUR)
private val aed1 = Money(100, AED)
private val eurNov30 = ExchangeRateInput(nov30, EUR, AMD, FixedDecimal.parse("393.16"), RateSource.CBA)
private val eurMarketDec1 = FetchedRate(EUR, dec1, FixedDecimal.parse("393"))

/** Writes [rows] into the repository like the real loader does; empty [rows] — the bank has nothing. */
private class RecordingLoader(private val repository: FakeExchangeRateRepository) : RatesHistoryLoader {
    var rows: List<ExchangeRateInput> = emptyList()
    val requests = mutableListOf<String>()

    override suspend fun load(
        currencies: Set<CurrencyCode>,
        from: LocalDate,
        to: LocalDate,
        onProgress: (HistoryProgress) -> Unit,
    ): HistoryResult {
        requests += "$currencies $from..$to"
        repository.upsertAll(rows.filter { it.base in currencies })
        return HistoryResult(rows.size, emptySet(), emptyList(), null)
    }
}

private class FixedMarket : MarketRatesSource {
    var rate: FetchedRate? = null

    override suspend fun latest(currency: CurrencyCode): FetchedRate =
        rate?.takeIf { it.currency == currency } ?: throw RatesSourceException("Market HTTP 503")
}

class DefaultAmountPrefillTest {
    private val clock = object : Clock {
        override fun now(): Instant = dec1Noon
    }
    private val exchangeRates = FakeExchangeRateRepository(listOf(usdNov20, usdNov30, gelNov30, aedMarketDec1))
    private val loader = RecordingLoader(exchangeRates)
    private val market = FixedMarket()
    private val service = DefaultAmountPrefill(
        FakeAccountRepository(listOf(acbaVisa, acbaMastercard, inecoCard, amdWithoutBank, usdCardWithBank)),
        FakeBankRateRepository(listOf(acbaCardDec1, acbaNonCashDec1, acbaCardNov25, inecoNonCashDec1, inecoCashDec1)),
        exchangeRates,
        loader,
        market,
        RateStore(exchangeRates),
        clock,
    )

    @Test
    fun `WHEN dollar purchase today on account with bank EXPECT bank card sell rate`() = runTest {
        // Prepare
        val expected: PrefillResult = PrefillResult.Ready(
            Prefill(Money(906_250, AMD), ConversionSource.BANK_CARD, Bank.ACBA, BankRateType.CARD, dec1, false),
        )

        // Do
        val actual = service.prefill(acbaVisa.id, usd25, dec1, PrefillDirection.EXPENSE)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN lari purchase by Visa EXPECT official cross to dollar with markup and bank sell rate`() = runTest {
        // Prepare
        val expected: PrefillResult = PrefillResult.Ready(
            Prefill(Money(1_427_282, AMD), ConversionSource.BANK_CARD, Bank.ACBA, BankRateType.CARD, dec1, true),
        )

        // Do
        val actual = service.prefill(acbaVisa.id, gel100, dec1, PrefillDirection.EXPENSE)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN lari purchase by Mastercard EXPECT no markup`() = runTest {
        // Prepare
        val expected: PrefillResult = PrefillResult.Ready(
            Prefill(Money(1_399_296, AMD), ConversionSource.BANK_CARD, Bank.ACBA, BankRateType.CARD, dec1, false),
        )

        // Do
        val actual = service.prefill(acbaMastercard.id, gel100, dec1, PrefillDirection.EXPENSE)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN lari income on Visa account EXPECT bank buy rate without markup`() = runTest {
        // Prepare
        val expected: PrefillResult = PrefillResult.Ready(
            Prefill(Money(1_379_995, AMD), ConversionSource.BANK_CARD, Bank.ACBA, BankRateType.CARD, dec1, false),
        )

        // Do
        val actual = service.prefill(acbaVisa.id, gel100, dec1, PrefillDirection.INCOME)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN dollar income on bank without card rate EXPECT non-cash buy rate`() = runTest {
        // Prepare
        val expected: PrefillResult = PrefillResult.Ready(
            Prefill(Money(895_000, AMD), ConversionSource.BANK_NONCASH, Bank.INECOBANK, BankRateType.NONCASH, dec1, false),
        )

        // Do
        val actual = service.prefill(inecoCard.id, usd25, dec1, PrefillDirection.INCOME)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN bank publishes no non-cash rate of needed side EXPECT official rate`() = runTest {
        // Prepare
        val expected: PrefillResult = PrefillResult.Ready(Prefill(Money(900_100, AMD), ConversionSource.CBA, null, null, nov30, false))

        // Do
        val actual = service.prefill(inecoCard.id, usd25, dec1, PrefillDirection.EXPENSE)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN purchase yesterday EXPECT newest snapshot of yesterday and today`() = runTest {
        // Prepare
        val expected: PrefillResult = PrefillResult.Ready(
            Prefill(Money(906_250, AMD), ConversionSource.BANK_CARD, Bank.ACBA, BankRateType.CARD, dec1, false),
        )

        // Do
        val actual = service.prefill(acbaVisa.id, usd25, nov30, PrefillDirection.EXPENSE)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN earlier purchase on day with snapshot EXPECT snapshot of that day`() = runTest {
        // Prepare
        val expected: PrefillResult = PrefillResult.Ready(
            Prefill(Money(902_500, AMD), ConversionSource.BANK_CARD, Bank.ACBA, BankRateType.CARD, nov25, false),
        )

        // Do
        val actual = service.prefill(acbaVisa.id, usd25, nov25, PrefillDirection.EXPENSE)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN earlier purchase on day without snapshot EXPECT official rate of that date`() = runTest {
        // Prepare
        val expected: PrefillResult = PrefillResult.Ready(Prefill(Money(912_500, AMD), ConversionSource.CBA, null, null, nov20, false))

        // Do
        val actual = service.prefill(acbaVisa.id, usd25, nov22, PrefillDirection.EXPENSE)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account has no bank EXPECT official rate`() = runTest {
        // Prepare
        val expected: PrefillResult = PrefillResult.Ready(Prefill(Money(900_100, AMD), ConversionSource.CBA, null, null, nov30, false))

        // Do
        val actual = service.prefill(amdWithoutBank.id, usd25, dec3, PrefillDirection.EXPENSE)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account not in drams EXPECT official cross rate without bank`() = runTest {
        // Prepare
        val expected: PrefillResult = PrefillResult.Ready(Prefill(Money(3_860, USD), ConversionSource.CBA, null, null, nov30, false))

        // Do
        val actual = service.prefill(usdCardWithBank.id, gel100, dec1, PrefillDirection.EXPENSE)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN official rate not stored EXPECT history of last month downloaded and used`() = runTest {
        // Prepare
        loader.rows = listOf(eurNov30)
        val expected: Pair<PrefillResult, List<String>> =
            PrefillResult.Ready(Prefill(Money(1_965_800, AMD), ConversionSource.CBA, null, null, nov30, false)) to
                listOf("[EUR] 2026-11-01..2026-12-01")

        // Do
        val actual: Pair<PrefillResult, List<String>> =
            service.prefill(amdWithoutBank.id, eur50, dec1, PrefillDirection.EXPENSE) to loader.requests

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN official source has no rate today EXPECT market rate`() = runTest {
        // Prepare
        market.rate = eurMarketDec1
        val expected: PrefillResult = PrefillResult.Ready(Prefill(Money(1_965_000, AMD), ConversionSource.MARKET, null, null, dec1, false))

        // Do
        val actual = service.prefill(amdWithoutBank.id, eur50, dec1, PrefillDirection.EXPENSE)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN official source has no rate yesterday EXPECT today's market rate`() = runTest {
        // Prepare
        market.rate = eurMarketDec1
        val expected: PrefillResult = PrefillResult.Ready(Prefill(Money(1_965_000, AMD), ConversionSource.MARKET, null, null, dec1, false))

        // Do
        val actual = service.prefill(amdWithoutBank.id, eur50, nov30, PrefillDirection.EXPENSE)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN stored rate is a market one EXPECT market source`() = runTest {
        // Prepare
        val expected: PrefillResult = PrefillResult.Ready(Prefill(Money(9_802, AMD), ConversionSource.MARKET, null, null, dec1, false))

        // Do
        val actual = service.prefill(amdWithoutBank.id, aed1, dec1, PrefillDirection.EXPENSE)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no rate anywhere for an earlier date EXPECT missing rate without market`() = runTest {
        // Prepare
        market.rate = eurMarketDec1
        val expected: PrefillResult = PrefillResult.MissingRate(EUR, nov20)

        // Do
        val actual = service.prefill(amdWithoutBank.id, eur50, nov20, PrefillDirection.EXPENSE)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN original in account currency EXPECT InvalidInput`() = runTest {
        // Prepare
        val original = usd25

        // Do / Check
        assertFailsWith<DomainException.InvalidInput> {
            service.prefill(usdCardWithBank.id, original, dec1, PrefillDirection.EXPENSE)
        }
    }
}
