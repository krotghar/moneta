package app.moneytracker.core.rates.internal

import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.rate.Bank
import app.moneytracker.core.model.rate.BankRate
import app.moneytracker.core.model.rate.BankRateType
import app.moneytracker.core.rates.BankRefreshResult
import app.moneytracker.core.rates.fake.FAKE_META
import app.moneytracker.core.rates.fake.FakeAccountRepository
import app.moneytracker.core.rates.fake.FakeBankRateRepository
import app.moneytracker.core.rates.source.FetchedRate
import app.moneytracker.core.rates.source.OfficialRatesSource
import app.moneytracker.core.rates.source.OfficialSnapshot
import app.moneytracker.core.rates.source.RatesSourceException
import app.moneytracker.core.rates.source.bank.BankRatesSource
import app.moneytracker.core.rates.source.bank.FetchedBankRate
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val GEL = CurrencyCode("GEL")
private val XAU = CurrencyCode("XAU")

private val dec1 = LocalDate(2026, 12, 1)
private val nov30 = LocalDate(2026, 11, 30)

// 08:00 UTC is 12:00 in Yerevan, the same calendar day.
private val dec1Noon = Instant.parse("2026-12-01T08:00:00Z")

private val acbaCard = Account(
    id = AccountId(Uuid.fromLongs(0, 1)),
    name = "ACBA card",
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
)
private val inecoCard = acbaCard.copy(id = AccountId(Uuid.fromLongs(0, 2)), rateBank = Bank.INECOBANK)
private val archivedArdshinCard = acbaCard.copy(id = AccountId(Uuid.fromLongs(0, 3)), rateBank = Bank.ARDSHINBANK, archived = true)
private val cardWithoutBank = acbaCard.copy(id = AccountId(Uuid.fromLongs(0, 4)), rateBank = null)

// USD 360.00 makes the 5 % bounds round: 342 and 378.
private val officialDec1 = OfficialSnapshot(
    nov30,
    listOf(
        FetchedRate(USD, nov30, FixedDecimal.parse("360")),
        FetchedRate(GEL, nov30, FixedDecimal.parse("138.98")),
    ),
)

private val acbaUsdCard = FetchedBankRate(Bank.ACBA, BankRateType.CARD, USD, FixedDecimal.parse("357.5"), FixedDecimal.parse("362.5"))
private val acbaGelNonCash = FetchedBankRate(Bank.ACBA, BankRateType.NONCASH, GEL, FixedDecimal.parse("129"), FixedDecimal.parse("142.5"))
private val acbaGold = FetchedBankRate(Bank.ACBA, BankRateType.NONCASH, XAU, FixedDecimal.parse("37768"), FixedDecimal.parse("46748"))
private val inecoUsdCard = FetchedBankRate(Bank.INECOBANK, BankRateType.CARD, USD, FixedDecimal.parse("358"), FixedDecimal.parse("363"))
private val inecoRubleInPlaceOfDollar =
    FetchedBankRate(Bank.INECOBANK, BankRateType.CASH, USD, FixedDecimal.parse("79.16"), FixedDecimal.parse("85.68"))
private val acbaUsdOnBounds = FetchedBankRate(Bank.ACBA, BankRateType.CARD, USD, FixedDecimal.parse("342"), FixedDecimal.parse("378"))
private val acbaUsdJustOutside =
    FetchedBankRate(Bank.ACBA, BankRateType.NONCASH, USD, FixedDecimal.parse("341.99"), FixedDecimal.parse("378.01"))
private val acbaUsdHuge = FetchedBankRate(Bank.ACBA, BankRateType.CASH, USD, FixedDecimal.parse("358"), FixedDecimal.parse("12345678"))

private val savedAcbaUsdCard = BankRate(dec1, Bank.ACBA, BankRateType.CARD, USD, FixedDecimal.parse("357.5"), FixedDecimal.parse("362.5"), dec1Noon)
private val savedAcbaUsdCardNov30 = savedAcbaUsdCard.copy(date = nov30)
private val savedAcbaGelSellOnly = BankRate(dec1, Bank.ACBA, BankRateType.NONCASH, GEL, null, FixedDecimal.parse("142.5"), dec1Noon)
private val savedInecoUsdCard = BankRate(dec1, Bank.INECOBANK, BankRateType.CARD, USD, FixedDecimal.parse("358"), FixedDecimal.parse("363"), dec1Noon)
private val savedAcbaUsdOnBounds = savedAcbaUsdCard.copy(buy = FixedDecimal.parse("342"), sell = FixedDecimal.parse("378"))
private val savedAcbaUsdHugeSellDropped = savedAcbaUsdCard.copy(type = BankRateType.CASH, buy = FixedDecimal.parse("358"), sell = null)

private val sourceDown = RatesSourceException("ACBA HTTP 503")

private class ReferenceOfficial(private val snapshot: OfficialSnapshot?) : OfficialRatesSource {
    override suspend fun latest(): OfficialSnapshot = snapshot ?: throw RatesSourceException("CBA HTTP 503")
    override suspend fun range(currencies: Set<CurrencyCode>, from: LocalDate, to: LocalDate): List<FetchedRate> =
        error("not used")
}

private class StubBankSource(
    override val banks: Set<Bank>,
    private val rates: List<FetchedBankRate>,
    private val error: Exception? = null,
) : BankRatesSource {
    val requested = mutableListOf<Set<Bank>>()

    override suspend fun fetch(banks: Set<Bank>): List<FetchedBankRate> {
        requested += banks
        error?.let { throw it }
        return rates.filter { it.bank in banks }
    }
}

class DefaultBankRatesRefresherTest {
    private val clock = object : Clock {
        override fun now(): Instant = dec1Noon
    }

    @Test
    fun `WHEN rates fetched EXPECT today's snapshot without values far from the official rate`() = runTest {
        // Prepare
        val repository = FakeBankRateRepository()
        val acba = StubBankSource(setOf(Bank.ACBA), listOf(acbaUsdCard, acbaGelNonCash, acbaGold))
        val rateAm = StubBankSource(Bank.entries.toSet(), listOf(inecoUsdCard, inecoRubleInPlaceOfDollar))
        val refresher = DefaultBankRatesRefresher(
            listOf(acba, rateAm), ReferenceOfficial(officialDec1), FakeAccountRepository(listOf(acbaCard, inecoCard)),
            repository, clock,
        )
        val expected: Pair<BankRefreshResult, List<BankRate>> =
            BankRefreshResult.Updated(setOf(Bank.ACBA, Bank.INECOBANK), emptyMap(), 5) to
                listOf(savedAcbaUsdCard, savedAcbaGelSellOnly, savedInecoUsdCard)

        // Do
        val result = refresher.refresh()
        val actual: Pair<BankRefreshResult, List<BankRate>> = result to repository.rates

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN values exactly 5 percent off, just beyond and huge EXPECT only bounds kept`() = runTest {
        // Prepare
        val repository = FakeBankRateRepository()
        val acba = StubBankSource(setOf(Bank.ACBA), listOf(acbaUsdOnBounds, acbaUsdJustOutside, acbaUsdHuge))
        val refresher = DefaultBankRatesRefresher(
            listOf(acba), ReferenceOfficial(officialDec1), FakeAccountRepository(listOf(acbaCard)), repository, clock,
        )
        val expected: List<BankRate> = listOf(savedAcbaUsdOnBounds, savedAcbaUsdHugeSellDropped)

        // Do
        refresher.refresh()
        val actual: List<BankRate> = repository.rates

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN bank's own source fails EXPECT aggregator asked for that bank`() = runTest {
        // Prepare
        val repository = FakeBankRateRepository()
        val acba = StubBankSource(setOf(Bank.ACBA), emptyList(), sourceDown)
        val rateAm = StubBankSource(Bank.entries.toSet(), listOf(acbaUsdCard))
        val refresher = DefaultBankRatesRefresher(
            listOf(acba, rateAm), ReferenceOfficial(officialDec1), FakeAccountRepository(listOf(acbaCard)), repository, clock,
        )
        val expected: Pair<List<BankRate>, List<Set<Bank>>> = listOf(savedAcbaUsdCard) to listOf(setOf(Bank.ACBA))

        // Do
        refresher.refresh()
        val actual: Pair<List<BankRate>, List<Set<Bank>>> = repository.rates to rateAm.requested

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no source gives a bank EXPECT bank reported as failed with last error`() = runTest {
        // Prepare
        val acba = StubBankSource(setOf(Bank.ACBA), emptyList(), sourceDown)
        val rateAm = StubBankSource(Bank.entries.toSet(), emptyList(), sourceDown)
        val refresher = DefaultBankRatesRefresher(
            listOf(acba, rateAm), ReferenceOfficial(officialDec1), FakeAccountRepository(listOf(acbaCard)),
            FakeBankRateRepository(), clock,
        )
        val expected: BankRefreshResult = BankRefreshResult.Updated(emptySet(), mapOf(Bank.ACBA to sourceDown), 0)

        // Do
        val actual = refresher.refresh()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN today's snapshot of every bank in use stored EXPECT no download`() = runTest {
        // Prepare
        val repository = FakeBankRateRepository(listOf(savedAcbaUsdCard))
        val rateAm = StubBankSource(Bank.entries.toSet(), listOf(acbaUsdCard))
        val refresher = DefaultBankRatesRefresher(
            listOf(rateAm), ReferenceOfficial(officialDec1), FakeAccountRepository(listOf(acbaCard, archivedArdshinCard)),
            repository, clock,
        )
        val expected: Pair<BankRefreshResult, List<Set<Bank>>> = BankRefreshResult.UpToDate to emptyList()

        // Do
        val actual: Pair<BankRefreshResult, List<Set<Bank>>> = refresher.refreshIfStale() to rateAm.requested

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only yesterday's snapshot stored EXPECT stale banks downloaded`() = runTest {
        // Prepare
        val repository = FakeBankRateRepository(listOf(savedAcbaUsdCardNov30, savedInecoUsdCard))
        val rateAm = StubBankSource(Bank.entries.toSet(), listOf(acbaUsdCard, inecoUsdCard))
        val refresher = DefaultBankRatesRefresher(
            listOf(rateAm), ReferenceOfficial(officialDec1), FakeAccountRepository(listOf(acbaCard, inecoCard)),
            repository, clock,
        )
        val expected: List<Set<Bank>> = listOf(setOf(Bank.ACBA))

        // Do
        refresher.refreshIfStale()
        val actual: List<Set<Bank>> = rateAm.requested

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no account has a bank EXPECT nothing to track`() = runTest {
        // Prepare
        val rateAm = StubBankSource(Bank.entries.toSet(), listOf(acbaUsdCard))
        val refresher = DefaultBankRatesRefresher(
            listOf(rateAm), ReferenceOfficial(officialDec1), FakeAccountRepository(listOf(cardWithoutBank)),
            FakeBankRateRepository(), clock,
        )
        val expected: Pair<BankRefreshResult, List<Set<Bank>>> = BankRefreshResult.NothingToTrack to emptyList()

        // Do
        val actual: Pair<BankRefreshResult, List<Set<Bank>>> = refresher.refreshIfStale() to rateAm.requested

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN official rates unavailable EXPECT failure and nothing saved`() = runTest {
        // Prepare
        val repository = FakeBankRateRepository()
        val refresher = DefaultBankRatesRefresher(
            listOf(StubBankSource(Bank.entries.toSet(), listOf(acbaUsdCard))), ReferenceOfficial(null),
            FakeAccountRepository(listOf(acbaCard)), repository, clock,
        )
        val expected: Pair<Boolean, List<BankRate>> = true to emptyList()

        // Do
        val actual: Pair<Boolean, List<BankRate>> = (refresher.refresh() is BankRefreshResult.Failed) to repository.rates

        // Check
        assertEquals(expected, actual)
    }
}
