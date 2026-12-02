package app.moneta.server

import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.rate.Bank
import app.moneta.core.model.rate.BankRateType
import app.moneta.core.rates.RatesCalendar
import app.moneta.core.rates.source.FetchedRate
import app.moneta.core.rates.source.MarketRatesSource
import app.moneta.core.rates.source.OfficialRatesSource
import app.moneta.core.rates.source.OfficialSnapshot
import app.moneta.core.rates.source.RatesSourceException
import app.moneta.core.rates.source.bank.BankRatesSource
import app.moneta.core.rates.source.bank.FetchedBankRate
import app.moneta.server.db.query
import app.moneta.server.db.update
import app.moneta.server.rates.RatesJob
import app.moneta.server.rates.RatesRepository
import app.moneta.server.rates.RatesSources
import app.moneta.sync.protocol.api.RatesResponse
import app.moneta.sync.protocol.api.SyncPaths
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

private val USD = CurrencyCode("USD")
private val EUR = CurrencyCode("EUR")

private fun dec(text: String) = FixedDecimal.parse(text)

private class FakeOfficial(var rates: Map<CurrencyCode, FixedDecimal>?, val date: LocalDate) : OfficialRatesSource {
    var rangeCalls = 0
    var rangeFails = false
    var rangeRows: List<FetchedRate> = emptyList()

    override suspend fun latest(): OfficialSnapshot {
        val current = rates ?: throw RatesSourceException("down")
        return OfficialSnapshot(date, current.map { FetchedRate(it.key, date, it.value) })
    }

    override suspend fun range(currencies: Set<CurrencyCode>, from: LocalDate, to: LocalDate): List<FetchedRate> {
        rangeCalls++
        if (rangeFails) throw RatesSourceException("history down")
        return rangeRows
    }
}

private class FakeMarket(var rate: FixedDecimal?, val date: LocalDate) : MarketRatesSource {
    override suspend fun latest(currency: CurrencyCode): FetchedRate =
        FetchedRate(currency, date, rate ?: throw RatesSourceException("down"))
}

private class FakeBankSource(
    override val banks: Set<Bank>,
    var rows: List<FetchedBankRate>?,
) : BankRatesSource {
    override suspend fun fetch(banks: Set<Bank>): List<FetchedBankRate> = rows ?: throw RatesSourceException("down")
}

class RatesJobTest {

    private val fixture = ServerFixture()
    private val today = RatesCalendar.today(fixture.clock)

    /** Живой счёт в USD, чтобы сервер знал, какую рыночную валюту грузить. */
    private fun addUsdAccount() {
        val family = UUID.randomUUID()
        fixture.db.tx { c ->
            c.update("insert into family (id, name, created_at) values (?, 'F', now())", family)
            c.update(
                """insert into sync_record (family_id, entity_type, record_id, fields, created_at, author_id, revision, updated_at)
                   values (?, 'ACCOUNT', 'a', '{"currency":{"v":"USD","t":"0000000001000-0000-d"}}'::jsonb, 1, 'x', 1, now())""",
                family,
            )
        }
    }

    private fun officialRow(currency: String): Pair<String, Long> = fixture.db.tx { c ->
        c.query("select source, rate from official_rate where currency = ?", currency) { it.getString(1) to it.getLong(2) }.single()
    }

    private fun maxRevision(): Long = fixture.db.tx { c ->
        c.query("select coalesce(max(revision), 0) from (select revision from official_rate union all select revision from bank_rate) r") { it.getLong(1) }.single()
    }

    private fun job(official: FakeOfficial, market: FakeMarket, vararg banks: FakeBankSource) =
        RatesJob(RatesSources(official, market, banks.toList()), RatesRepository(fixture.db), fixture.db, fixture.clock)

    @Test
    fun `WHEN official rate arrives after a market one EXPECT CBA replaces MARKET`() = runBlocking {
        // Prepare
        addUsdAccount()
        val official = FakeOfficial(null, today)
        val job = job(official, FakeMarket(dec("400"), today))
        job.refresh()
        official.rates = mapOf(USD to dec("401"))
        val expected = "CBA" to dec("401").scaled

        // Do
        job.refresh()
        val actual = officialRow("USD")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN market rate arrives after an official one EXPECT MARKET does not overwrite CBA`() = runBlocking {
        // Prepare
        addUsdAccount()
        val official = FakeOfficial(mapOf(USD to dec("401")), today)
        val job = job(official, FakeMarket(dec("400"), today))
        job.refresh()
        official.rates = null
        val expected = "CBA" to dec("401").scaled

        // Do
        job.refresh()
        val actual = officialRow("USD")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN official source is down EXPECT the market rate is stored for account currencies`() = runBlocking {
        // Prepare
        addUsdAccount()
        val job = job(FakeOfficial(null, today), FakeMarket(dec("400"), today))
        val expected = "MARKET" to dec("400").scaled

        // Do
        job.refresh()
        val actual = officialRow("USD")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN refreshing the same data twice EXPECT revision does not grow`() = runBlocking {
        // Prepare
        val bank = FakeBankSource(
            setOf(Bank.ACBA),
            listOf(FetchedBankRate(Bank.ACBA, BankRateType.CASH, USD, dec("399"), dec("402"))),
        )
        val job = job(FakeOfficial(mapOf(USD to dec("400")), today), FakeMarket(null, today), bank)
        job.refresh()
        val expected = maxRevision()

        // Do
        job.refresh()
        val actual = maxRevision()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a bank side differs from official by more than 5 percent EXPECT that side dropped`() = runBlocking {
        // Prepare
        val bank = FakeBankSource(
            setOf(Bank.ACBA),
            listOf(FetchedBankRate(Bank.ACBA, BankRateType.CASH, USD, dec("399"), dec("500"))),
        )
        val job = job(FakeOfficial(mapOf(USD to dec("400")), today), FakeMarket(null, today), bank)
        val expected = listOf(dec("399").scaled to null)

        // Do
        job.refresh()
        val actual = fixture.db.tx { c ->
            c.query("select buy, sell from bank_rate") { it.getLong(1) to it.getLong(2).takeUnless { _ -> it.wasNull() } }
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one bank source fails EXPECT other banks are still stored`() = runBlocking {
        // Prepare
        val failing = FakeBankSource(setOf(Bank.ACBA), null)
        val working = FakeBankSource(
            setOf(Bank.ARDSHINBANK),
            listOf(FetchedBankRate(Bank.ARDSHINBANK, BankRateType.CASH, USD, dec("399"), dec("402"))),
        )
        val job = job(FakeOfficial(mapOf(USD to dec("400")), today), FakeMarket(null, today), failing, working)
        val expected = listOf("ARDSHINBANK")

        // Do
        job.refresh()
        val actual = fixture.db.tx { c -> c.query("select distinct bank from bank_rate") { it.getString(1) } }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN requesting rates in pages EXPECT cursor over both tables`() = testApplication {
        // Prepare
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val bank = FakeBankSource(
            setOf(Bank.ACBA),
            listOf(FetchedBankRate(Bank.ACBA, BankRateType.CASH, USD, dec("399"), dec("402"))),
        )
        job(FakeOfficial(mapOf(USD to dec("400"), EUR to dec("430")), today), FakeMarket(null, today), bank).refresh()

        // Do
        val first: RatesResponse = client.get(SyncPaths.RATES + "?limit=2") { bearer(owner.token) }.body()
        val second: RatesResponse = client.get(SyncPaths.RATES + "?after=${first.after}&limit=2") { bearer(owner.token) }.body()
        val actual = listOf(first.official.size + first.bank.size to first.hasMore, second.official.size + second.bank.size to second.hasMore)

        // Check
        assertEquals(listOf(2 to true, 1 to false), actual)
    }

    @Test
    fun `WHEN history load failed once EXPECT it is retried on the next refresh and then not repeated`() = runBlocking {
        // Prepare
        val official = FakeOfficial(mapOf(USD to dec("400")), today)
        official.rangeFails = true
        official.rangeRows = listOf(FetchedRate(USD, LocalDate.parse("2020-01-01"), dec("390")))
        val job = job(official, FakeMarket(null, today))
        job.refresh()
        official.rangeFails = false
        job.refresh()
        val expected = 2

        // Do
        job.refresh()
        val actual = official.rangeCalls

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a bank row has a lower revision than a later official row EXPECT pages in revision order`() = testApplication {
        // Prepare
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val official = FakeOfficial(mapOf(USD to dec("400")), today)
        val bank = FakeBankSource(
            setOf(Bank.ACBA),
            listOf(FetchedBankRate(Bank.ACBA, BankRateType.CASH, USD, dec("399"), dec("402"))),
        )
        val job = job(official, FakeMarket(null, today), bank)
        job.refresh()
        official.rates = mapOf(USD to dec("401"))
        job.refresh()

        // Do
        val first: RatesResponse = client.get(SyncPaths.RATES + "?limit=1") { bearer(owner.token) }.body()
        val second: RatesResponse = client.get(SyncPaths.RATES + "?after=${first.after}&limit=1") { bearer(owner.token) }.body()
        val actual = listOf(first.bank.size to first.official.size, second.bank.size to second.official.size)

        // Check
        assertEquals(listOf(1 to 0, 0 to 1), actual)
    }
}
