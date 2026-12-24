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
import app.moneta.sync.protocol.api.OfficialRateSource
import app.moneta.sync.protocol.api.SyncPaths
import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration

private val USD = CurrencyCode("USD")
private val EUR = CurrencyCode("EUR")
private val TRY = CurrencyCode("TRY")

private fun isWorkingDay(date: LocalDate) =
    date.dayOfWeek != DayOfWeek.SATURDAY && date.dayOfWeek != DayOfWeek.SUNDAY && !(date.month == Month.JANUARY && date.day <= 7)

private fun workingDays(from: LocalDate, to: LocalDate): List<LocalDate> =
    generateSequence(from) { it.plus(1, DateTimeUnit.DAY) }.takeWhile { it <= to }.filter(::isWorkingDay).toList()

private data class RangeCall(val currencies: Set<CurrencyCode>, val from: LocalDate, val to: LocalDate)

/** ЦБ, который котирует каждую валюту со своей даты и помнит, что у него спрашивали. */
private class ArchiveOfficial(private val today: LocalDate) : OfficialRatesSource {
    val quotedFrom = mutableMapOf(USD to RatesCalendar.OFFICIAL_HISTORY_START, EUR to RatesCalendar.OFFICIAL_HISTORY_START)
    val calls = mutableListOf<RangeCall>()
    var latestRate = "400"

    /** Номер запроса в [calls], на котором источник падает. */
    var failOnCall = 0
    var rangeFails = false
    var zeroLastRow = false
    var latestFails = false
    var oneRowPerCall = false

    /** Лишнее, что источник добавляет к ответу сверх спрошенного; `to` — конец порции. */
    var extraRows: (to: LocalDate) -> List<FetchedRate> = { emptyList() }

    /** Пока не завершён, запрос истории висит; [rangeEntered] — что он уже начался. */
    var rangeGate: CompletableDeferred<Unit>? = null
    val rangeEntered = CompletableDeferred<Unit>()

    override suspend fun latest(): OfficialSnapshot {
        if (latestFails) throw RatesSourceException("latest down")
        val date = generateSequence(today) { it.minus(1, DateTimeUnit.DAY) }.first(::isWorkingDay)
        return OfficialSnapshot(date, quotedFrom.keys.map { FetchedRate(it, date, FixedDecimal.parse(latestRate)) })
    }

    override suspend fun range(currencies: Set<CurrencyCode>, from: LocalDate, to: LocalDate): List<FetchedRate> {
        calls += RangeCall(currencies, from, to)
        rangeEntered.complete(Unit)
        rangeGate?.await()
        if (rangeFails || calls.size == failOnCall) throw RatesSourceException("history down")
        val rows = currencies.sortedBy { it.value }.flatMap { currency ->
            val start = quotedFrom[currency] ?: return@flatMap emptyList()
            workingDays(maxOf(from, start), to).let { if (oneRowPerCall) it.takeLast(1) else it }
                .map { FetchedRate(currency, it, FixedDecimal.parse("390")) }
        } + extraRows(to)
        if (!zeroLastRow || rows.isEmpty()) return rows
        return rows.dropLast(1) + FetchedRate(rows.last().currency, rows.last().date, FixedDecimal(0))
    }
}

private class SettableMarket(private val date: LocalDate) : MarketRatesSource {
    var rate = "10"
    override suspend fun latest(currency: CurrencyCode): FetchedRate = FetchedRate(currency, date, FixedDecimal.parse(rate))
}

private class SettableBank : BankRatesSource {
    var buy = "398"
    override val banks: Set<Bank> = setOf(Bank.ACBA)
    override suspend fun fetch(wanted: Set<Bank>): List<FetchedBankRate> =
        listOf(FetchedBankRate(Bank.ACBA, BankRateType.CASH, USD, FixedDecimal.parse(buy), null))
}

class RatesHistoryTest {
    private val today = RatesCalendar.today(TestClock())
    private val official = ArchiveOfficial(today)
    private val market = SettableMarket(today)
    private val bank = SettableBank()
    private val fixture = ServerFixture(RatesSources(official, market, listOf(bank)), ratesEnabled = true)
    private val repository = RatesRepository(fixture.db)
    private val family = UUID.randomUUID()
    private var revision = 0L

    private val opDate = LocalDate(2027, 3, 10)
    private val targetStart = LocalDate(2027, 1, 1)

    init {
        fixture.db.tx { c -> c.update("insert into family (id, name, created_at) values (?, 'F', now())", family) }
    }

    private fun job() = RatesJob(
        RatesSources(official, market, listOf(bank)), repository, fixture.db, fixture.clock, historyPause = Duration.ZERO,
    )

    private fun record(type: String, id: String, vararg fields: Pair<String, Any>) {
        val json = fields.toMap().entries.joinToString(",", "{", "}") { (name, value) ->
            val encoded = if (value is Number) "$value" else "\"$value\""
            "\"$name\":{\"v\":$encoded,\"t\":\"0000000001000-0000-d\"}"
        }
        revision++
        fixture.db.tx { c ->
            c.update(
                """insert into sync_record (family_id, entity_type, record_id, fields, created_at, author_id, revision, updated_at)
                   values (?, ?, ?, ?::jsonb, 1, 'x', ?, now())""",
                family, type, id, json, revision,
            )
        }
    }

    private fun account(id: String, currency: CurrencyCode, vararg fields: Pair<String, Any>) =
        record("ACCOUNT", id, "currency" to currency.value, "startBalance" to 0, "startDate" to "2020-01-01", *fields)

    private fun expense(id: String, accountId: String, date: LocalDate, vararg fields: Pair<String, Any>) =
        record("OPERATION", id, "kind" to "EXPENSE", "outcomeAccountId" to accountId, "date" to date.toString(), *fields)

    /** Семья с долларовой операцией, свежие курсы и 30 дней истории уже загружены. */
    private fun usdFamilyAfterDailyRefresh(date: LocalDate = opDate) = runBlocking {
        account("usd", USD)
        expense("old", "usd", date)
        job().refresh()
        official.calls.clear()
    }

    private fun cycle() = runBlocking { withTimeout(60_000) { job().cycle() } }

    private fun storedDates(currency: CurrencyCode): List<LocalDate> = fixture.db.tx { c ->
        c.query("select date::text from official_rate where currency = ? order by date", currency.value) { LocalDate.parse(it.getString(1)) }
    }

    private fun revisions(currency: CurrencyCode): Map<LocalDate, Long> = fixture.db.tx { c ->
        c.query("select date::text, revision from official_rate where currency = ?", currency.value) {
            LocalDate.parse(it.getString(1)) to it.getLong(2)
        }.toMap()
    }

    private fun need(): Pair<Set<String>, LocalDate>? = fixture.db.tx { c -> repository.historyNeed(c, quoted = setOf("USD", "EUR"))?.let { it.currencies to it.earliest } }

    @Test
    fun `WHEN there is a three years old operation EXPECT rates back to its date in portions of a year at most`() {
        // Prepare
        usdFamilyAfterDailyRefresh()
        val expected = true to true

        // Do
        cycle()
        val actual = (storedDates(USD).first() <= opDate) to official.calls.all { it.from > it.to.minus(1, DateTimeUnit.YEAR) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the operation is in the middle of a year EXPECT history asked from the 1st of January`() {
        // Prepare
        usdFamilyAfterDailyRefresh(LocalDate(2027, 7, 15))

        // Do
        cycle()
        val actual = official.calls.minOf { it.from }

        // Check
        val expected = LocalDate(2027, 1, 1)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the source fails on the second portion EXPECT the first one saved`() {
        // Prepare
        usdFamilyAfterDailyRefresh()
        official.failOnCall = 2

        // Do
        cycle()
        val actual = storedDates(USD).first()

        // Check
        val expected = workingDays(official.calls.first().from, today).first()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the next run follows a failed one EXPECT it asks only for what is below the saved border`() {
        // Prepare
        usdFamilyAfterDailyRefresh()
        official.failOnCall = 2
        cycle()
        val border = storedDates(USD).first()
        official.calls.clear()
        official.failOnCall = 0

        // Do
        cycle()
        val actual = official.calls.maxOf { it.to }

        // Check
        val expected = border.minus(1, DateTimeUnit.DAY)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new job continues after a failure EXPECT every working day stored`() {
        // Prepare
        usdFamilyAfterDailyRefresh()
        official.failOnCall = 2
        cycle()
        official.failOnCall = 0

        // Do
        cycle()
        val actual = storedDates(USD)

        // Check
        val expected = workingDays(targetStart, today)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new job starts after the full load EXPECT no range requests`() {
        // Prepare
        usdFamilyAfterDailyRefresh()
        cycle()
        official.calls.clear()

        // Do
        cycle()
        val actual = official.calls

        // Check
        val expected = emptyList<RangeCall>()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN writing a portion fails midway EXPECT none of its rows stored`() {
        // Prepare
        usdFamilyAfterDailyRefresh()
        official.zeroLastRow = true
        val expected = storedDates(USD)

        // Do
        cycle()
        val actual = storedDates(USD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an earlier operation appears EXPECT only the new years loaded`() {
        // Prepare
        usdFamilyAfterDailyRefresh()
        cycle()
        val border = storedDates(USD).first()
        official.calls.clear()
        expense("older", "usd", LocalDate(2024, 5, 5))

        // Do
        cycle()
        val actual = official.calls.maxOf { it.to } to storedDates(USD).first()

        // Check
        val expected = border.minus(1, DateTimeUnit.DAY) to workingDays(LocalDate(2024, 1, 1), today).first()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the earliest operation is on a Sunday EXPECT a rate not later than it`() {
        // Prepare
        val sunday = LocalDate(2027, 3, 7)
        usdFamilyAfterDailyRefresh(sunday)

        // Do
        cycle()
        val actual = storedDates(USD).first() <= sunday

        // Check
        val expected = true
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the earliest operation is on the 2nd of January EXPECT a rate not later than it`() {
        // Prepare
        val holiday = LocalDate(2027, 1, 2)
        usdFamilyAfterDailyRefresh(holiday)

        // Do
        cycle()
        val actual = storedDates(USD).first() <= holiday

        // Check
        val expected = true
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the history source is down EXPECT today's official, market and bank rates still refreshed`() {
        // Prepare
        account("usd", USD)
        account("try", TRY)
        expense("old", "usd", opDate)
        official.rangeFails = true
        cycle()
        official.latestRate = "401"
        market.rate = "11"
        bank.buy = "399"

        // Do
        cycle()
        val actual = fixture.db.tx { c ->
            c.query("select currency, source, rate from official_rate where currency in ('USD', 'TRY') order by currency desc") {
                "${it.getString(1)} ${it.getString(2)} ${FixedDecimal(it.getLong(3))}"
            } + c.query("select bank, buy from bank_rate") { "${it.getString(1)} ${FixedDecimal(it.getLong(2))}" }
        }

        // Check
        val expected = listOf("USD CBA 401", "TRY MARKET 11", "ACBA 399")
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money is transferred from drams to dollars EXPECT dollars needed from that date`() {
        // Prepare
        account("amd", RatesCalendar.AMD)
        account("usd", USD)
        record("OPERATION", "t", "kind" to "TRANSFER", "outcomeAccountId" to "amd", "incomeAccountId" to "usd", "date" to opDate.toString())

        // Do
        val actual = need()

        // Check
        val expected = setOf("USD") to opDate
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a dollar account has a start balance EXPECT dollars needed from its start date`() {
        // Prepare
        account("usd", USD, "startBalance" to 100, "startDate" to opDate.toString())

        // Do
        val actual = need()

        // Check
        val expected = setOf("USD") to opDate
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a dollar account has no start balance and no operations EXPECT nothing needed`() {
        // Prepare
        account("usd", USD, "startDate" to opDate.toString())

        // Do
        val actual = need()

        // Check
        val expected = null
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money is allocated in euros EXPECT euros needed from the first day of the month`() {
        // Prepare
        record("BUDGET_ALLOCATION", "c|2027-03", "month" to "2027-03", "currency" to "EUR", "amount" to 100)

        // Do
        val actual = need()

        // Check
        val expected = setOf("EUR") to LocalDate(2027, 3, 1)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there is a dollar debt EXPECT dollars needed from its date`() {
        // Prepare
        account("usd", USD)
        record("OPERATION", "d", "kind" to "DEBT", "incomeAccountId" to "usd", "payeeId" to "p", "date" to opDate.toString())

        // Do
        val actual = need()

        // Check
        val expected = setOf("USD") to opDate
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the main currency is dollars EXPECT dollars needed for operations in drams`() {
        // Prepare
        record("SETTING", "main_currency", "value" to "USD")
        account("amd", RatesCalendar.AMD)
        expense("e", "amd", opDate)

        // Do
        val actual = need()

        // Check
        val expected = setOf("USD") to opDate
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an older operation and an older account are deleted EXPECT they are not counted`() {
        // Prepare
        account("usd", USD)
        account("eur", EUR, "deletedAt" to 1)
        expense("live", "usd", opDate)
        expense("deleted", "usd", LocalDate(2021, 1, 1), "deletedAt" to 1)
        expense("of deleted account", "eur", LocalDate(2022, 1, 1))

        // Do
        val actual = need()

        // Check
        val expected = setOf("USD") to opDate
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN all data is in drams EXPECT nothing needed`() {
        // Prepare
        account("amd", RatesCalendar.AMD, "startBalance" to 100)
        expense("e", "amd", opDate)

        // Do
        val actual = need()

        // Check
        val expected = null
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only the original currency of a dram operation is foreign EXPECT nothing needed`() {
        // Prepare
        account("amd", RatesCalendar.AMD)
        expense("e", "amd", opDate, "originalAmount" to 100, "originalCurrency" to "USD")

        // Do
        val actual = need()

        // Check
        val expected = null
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a start balance has a broken old date EXPECT the archive start as the limit and no more requests`() {
        // Prepare
        account("usd", USD, "startBalance" to 100, "startDate" to "0202-05-01")
        runBlocking { job().refresh() }
        official.calls.clear()
        cycle()
        val firstAsked = official.calls.minOf { it.from }
        official.calls.clear()

        // Do
        cycle()
        val actual = firstAsked to official.calls

        // Check
        val expected = RatesCalendar.OFFICIAL_HISTORY_START to emptyList<RangeCall>()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an operation is dated before the archive EXPECT it not to deepen the history`() {
        // Prepare
        usdFamilyAfterDailyRefresh()
        expense("broken", "usd", LocalDate(202, 5, 1))

        // Do
        cycle()
        val actual = official.calls.minOf { it.from }

        // Check
        assertEquals(targetStart, actual)
    }

    @Test
    fun `WHEN a new currency appears later EXPECT its history above old revisions and old rows untouched`() {
        // Prepare
        usdFamilyAfterDailyRefresh()
        cycle()
        account("eur", EUR)
        expense("euro", "eur", opDate)
        val usdBefore = revisions(USD)
        val eurBefore = revisions(EUR)
        val maxBefore = (usdBefore.values + eurBefore.values).max()

        // Do
        cycle()
        val added = revisions(EUR).filterKeys { it !in eurBefore }.values
        val actual = revisions(USD) to (added.isNotEmpty() && added.all { it > maxBefore })

        // Check
        val expected = usdBefore to true
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the bank did not quote a currency earlier EXPECT one request for it per run`() {
        // Prepare
        official.quotedFrom[EUR] = today.minus(6, DateTimeUnit.MONTH)
        usdFamilyAfterDailyRefresh()
        account("eur", EUR)
        expense("euro", "eur", opDate)
        cycle()
        official.calls.clear()

        // Do
        cycle()
        val actual = official.calls.map { it.currencies }

        // Check
        val expected = listOf(setOf(EUR))
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the bank did not quote one currency earlier EXPECT the other loaded to the end`() {
        // Prepare
        official.quotedFrom[EUR] = today.minus(6, DateTimeUnit.MONTH)
        usdFamilyAfterDailyRefresh()
        account("eur", EUR)
        expense("euro", "eur", opDate)

        // Do
        cycle()
        val actual = storedDates(USD)

        // Check
        val expected = workingDays(targetStart, today)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the bank does not quote a currency at all EXPECT it is not requested`() {
        // Prepare
        usdFamilyAfterDailyRefresh()
        account("try", TRY)
        expense("lira", "try", opDate)

        // Do
        cycle()
        val actual = official.calls.flatMap { it.currencies }.toSet()

        // Check
        val expected = setOf(USD)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an older operation is in a currency the bank does not quote EXPECT dollars not loaded deeper`() {
        // Prepare
        usdFamilyAfterDailyRefresh()
        account("try", TRY)
        expense("lira", "try", LocalDate(2024, 5, 5))

        // Do
        cycle()
        val actual = storedDates(USD).first()

        // Check
        val expected = workingDays(targetStart, today).first()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the main currency is dollars and the operation in liras EXPECT dollars loaded to its date`() {
        // Prepare
        record("SETTING", "main_currency", "value" to "USD")
        account("try", TRY)
        expense("lira", "try", LocalDate(2024, 5, 5))
        runBlocking { job().refresh() }

        // Do
        cycle()
        val actual = storedDates(USD).first()

        // Check
        val expected = workingDays(LocalDate(2024, 1, 1), today).first()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the source returns a row per request EXPECT one run to stop after 40 requests`() {
        // Prepare
        usdFamilyAfterDailyRefresh()
        official.oneRowPerCall = true

        // Do
        cycle()
        val actual = official.calls.size

        // Check
        val expected = 40
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a run stopped at the request limit EXPECT the next one to go deeper`() {
        // Prepare
        usdFamilyAfterDailyRefresh()
        official.oneRowPerCall = true
        cycle()
        val reached = storedDates(USD).first()

        // Do
        cycle()
        val actual = storedDates(USD).first() < reached

        // Check
        val expected = true
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the border of one currency is just above the portion start EXPECT that currency still loaded to the end`() {
        // Prepare
        account("usd", USD)
        account("eur", EUR)
        expense("dollar", "usd", opDate)
        expense("euro", "eur", opDate)
        // Порция долларов начинается в воскресенье 2029-02-18, до границы евро в ней нет рабочих дней.
        fixture.db.tx { c ->
            for ((currency, date) in listOf("USD" to "2030-02-18", "EUR" to "2029-02-19")) {
                repository.upsertOfficial(c, date, currency, 1, OfficialRateSource.CBA, 0)
            }
        }

        // Do
        cycle()
        val actual = storedDates(EUR).first()

        // Check
        val expected = workingDays(targetStart, today).first()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the server is started with rates enabled EXPECT health answered while the history hangs and the history loaded`() {
        // Prepare
        usdFamilyAfterDailyRefresh()
        val gate = CompletableDeferred<Unit>()
        official.rangeGate = gate

        testApplication {
            application { module(fixture.deps, historyPause = Duration.ZERO) }
            startApplication()
            withTimeout(30_000) { official.rangeEntered.await() }

            // Do
            val health = client.get(SyncPaths.HEALTH).status
            gate.complete(Unit)
            withContext(Dispatchers.Default) {
                withTimeout(30_000) { while (storedDates(USD).first() > opDate) delay(20) }
            }
            val actual = health to (storedDates(USD).first() <= opDate)

            // Check
            val expected = HttpStatusCode.OK to true
            assertEquals(expected, actual)
        }
    }

    @Test
    fun `WHEN the source returns a foreign currency and a date outside the portion EXPECT them not stored`() {
        // Prepare
        usdFamilyAfterDailyRefresh()
        official.extraRows = { to ->
            listOf(
                FetchedRate(CurrencyCode("GBP"), to, FixedDecimal.parse("500")),
                FetchedRate(USD, LocalDate(2001, 3, 5), FixedDecimal.parse("500")),
            )
        }

        // Do
        cycle()
        val actual = storedDates(CurrencyCode("GBP")) to storedDates(USD).first()

        // Check
        val expected = emptyList<LocalDate>() to workingDays(targetStart, today).first()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the latest rates are unavailable EXPECT the history still loaded`() {
        // Prepare
        usdFamilyAfterDailyRefresh()
        official.latestFails = true

        // Do
        cycle()
        val actual = storedDates(USD).first()

        // Check
        val expected = workingDays(targetStart, today).first()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the 30 days failed and one currency got deep history EXPECT the next run to load 30 days of the others`() {
        // Prepare
        account("usd", USD)
        expense("old", "usd", opDate)
        official.failOnCall = 1
        cycle()

        // Do
        cycle()
        val actual = storedDates(EUR).first()

        // Check
        val expected = workingDays(today.minus(30, DateTimeUnit.DAY), today).first()
        assertEquals(expected, actual)
    }
}
