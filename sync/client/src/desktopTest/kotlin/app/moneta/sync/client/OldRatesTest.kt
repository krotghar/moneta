package app.moneta.sync.client

import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.AnalyticsService
import app.moneta.core.analytics.AnalyticsState
import app.moneta.core.analytics.AnalyticsWarning
import app.moneta.core.analytics.report.incomeExpense
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.budget.BudgetWarning
import app.moneta.core.budget.NoExpectedRecurring
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.rate.ExchangeRateInput
import app.moneta.core.model.rate.RateSource
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.rates.RatesCalendar
import app.moneta.core.rates.RatesRefresher
import app.moneta.core.rates.ServerRates
import app.moneta.core.rates.di.ratesModule
import app.moneta.core.rates.source.FetchedRate
import app.moneta.core.rates.source.MarketRatesSource
import app.moneta.core.rates.source.OfficialRatesSource
import app.moneta.core.rates.source.OfficialSnapshot
import app.moneta.core.rates.source.RatesSourceException
import app.moneta.server.rates.RatesSources
import app.moneta.sync.client.api.SyncApi
import app.moneta.sync.client.web.WebSessionStore
import app.moneta.sync.client.web.WebSessionTokenStore
import app.moneta.sync.client.web.WebSignInFlow
import app.moneta.sync.client.web.WebTabState
import app.moneta.sync.protocol.api.RatesResponse
import io.ktor.client.plugins.cookies.AcceptAllCookiesStorage
import io.ktor.client.plugins.cookies.CookiesStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.yearMonth
import org.koin.dsl.module
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")

/** The bank's archive: a rate for every working day of any year, different from day to day. */
private class BankArchive(private val today: LocalDate) : OfficialRatesSource {
    override suspend fun latest(): OfficialSnapshot {
        val date = generateSequence(today) { it.minus(1, DateTimeUnit.DAY) }.first(::isWorkingDay)
        return OfficialSnapshot(date, listOf(FetchedRate(USD, date, rateOn(date))))
    }

    override suspend fun range(currencies: Set<CurrencyCode>, from: LocalDate, to: LocalDate): List<FetchedRate> =
        if (USD !in currencies) emptyList()
        else generateSequence(from) { it.plus(1, DateTimeUnit.DAY) }.takeWhile { it <= to }.filter(::isWorkingDay)
            .map { FetchedRate(USD, it, rateOn(it)) }.toList()

    private fun isWorkingDay(date: LocalDate) = date.dayOfWeek != DayOfWeek.SATURDAY && date.dayOfWeek != DayOfWeek.SUNDAY

    private fun rateOn(date: LocalDate) = FixedDecimal.parse((380 + date.toEpochDays() % 40).toString())
}

/** The sources as a web page sees them: closed. */
private object ClosedSources : OfficialRatesSource, MarketRatesSource {
    override suspend fun latest(): OfficialSnapshot = throw RatesSourceException("closed")
    override suspend fun range(currencies: Set<CurrencyCode>, from: LocalDate, to: LocalDate): List<FetchedRate> =
        throw RatesSourceException("closed")
    override suspend fun latest(currency: CurrencyCode): FetchedRate = throw RatesSourceException("closed")
}

/** What the budget and the analytics say about one month; warnings are the amounts left out for want of a rate. */
private data class MonthFigures(
    val budgetSpentMinor: Long,
    val budgetWarnings: List<BudgetWarning>,
    val analyticsSpentMinor: Long,
    val analyticsWarnings: List<AnalyticsWarning>,
)

/** Every page of `/v1/rates` the client asked for: the cursor it sent and the official rates it got, as date and currency. */
private class RatesRequests {
    val pages = mutableListOf<Pair<Long, List<Pair<String, String>>>>()

    fun wrap(api: SyncApi): SyncApi = object : SyncApi by api {
        override suspend fun rates(baseUrl: String, token: String, after: Long, limit: Int): RatesResponse =
            api.rates(baseUrl, token, after, limit).also { page -> pages += after to page.official.map { it.date to it.currency } }
    }
}

/**
 * A family whose first phone has the whole rate history (the import loads it) and has an old and a recent expense
 * in dollars. The other clients get rates their usual way, after the server has run its rates job.
 */
class OldRatesTest {
    private val start = System.currentTimeMillis()
    private val today = RatesCalendar.today(MutableClock(start))
    private val oldDay = today.minus(2, DateTimeUnit.YEAR)
    private val recentDay = today.minus(7, DateTimeUnit.DAY)
    private val archive = BankArchive(today)
    private val serverSources = RatesSources(archive, ClosedSources, emptyList())
    private val server = TestServer()
    private val clients = mutableListOf<TestClient>()
    // The flow runs beside the test body: runBlocking would wait for it forever.
    private val flows = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val owner = client("owner")

    @AfterTest
    fun tearDown() {
        flows.cancel()
        clients.forEach { it.close() }
        server.close()
    }

    private fun client(
        name: String,
        tokens: SyncTokenStore = InMemorySyncTokenStore(),
        cookies: CookiesStorage? = null,
        wrapApi: (SyncApi) -> SyncApi = { it },
    ): TestClient {
        val client = TestClient(name, start, tokens = tokens, cookies = cookies, wrapApi = wrapApi)
        client.koin.loadModules(
            listOf(
                module {
                    single { BudgetService(get(), get(), get(), get(), get(), get(), NoExpectedRecurring, get(), get(), Dispatchers.Default) }
                    single { AnalyticsService(get(), get(), get(), get(), get(), get(), get(), get(), get(), Dispatchers.Default) }
                },
            ),
        )
        clients += client
        return client
    }

    /**
     * The app's own daily refresh of the client, only the outside sources are replaced. [ratesModule] is one object that
     * keeps its singletons, so only one client of a test may load it: a second one would write into the first one's database.
     */
    private suspend fun TestClient.dailyRates(official: OfficialRatesSource) {
        koin.loadModules(
            listOf(
                ratesModule,
                module {
                    single<OfficialRatesSource> { official }
                    single<MarketRatesSource> { ClosedSources }
                    single<ServerRates> { ServerRatesAdapter(engine, get()) }
                },
            ),
        )
        get<RatesRefresher>().refreshIfStale()
    }

    private suspend fun ownerFamily(withHistory: Boolean = true) {
        owner.get<SettingsRepository>().setMainCurrency(AMD)
        owner.get<SettingsRepository>().setBudgetStartMonth(oldDay.yearMonth)
        val card = owner.accounts.create(
            AccountInput("Dollar card", AccountType.CARD, USD, inBudget = true, archived = false, startBalanceMinor = 0, startDate = oldDay.minus(1, DateTimeUnit.YEAR), loanTerms = null),
        )
        val travel = owner.categories.create(CategoryInput(null, "Travel", CategoryKind.EXPENSE, false, null, null))
        owner.operations.create(OperationInput(oldDay, OperationDetails.Expense(card, 100_00, travel, null), "old hotel", emptySet()))
        owner.operations.create(OperationInput(recentDay, OperationDetails.Expense(card, 50_00, travel, null), "recent hotel", emptySet()))
        owner.get<ExchangeRateRepository>().upsertAll(
            archive.range(setOf(USD), oldDay.minus(1, DateTimeUnit.MONTH), today).map { ExchangeRateInput(it.date, USD, AMD, it.perUnit, RateSource.CBA) },
        )
        owner.engine.createFamily(server.url, server.secret, "Family", "Мама", "Pixel")
        if (withHistory) server.refreshRates(serverSources) else server.refreshDailyRates(serverSources)
    }

    private suspend fun webTab(): TestClient {
        val store = WebSessionStore()
        val tab = client("tab", WebSessionTokenStore(store), AcceptAllCookiesStorage())
        val flow = WebSignInFlow(tab.api, tab.engine, store, OnlyTab, server.url, "Chrome · macOS", pollMillis = 20)
        flows.launch { flow.run() }
        withTimeout(20_000) {
            val code = (flow.state.first { it is WebTabState.SignIn && it.code != null } as WebTabState.SignIn).code!!
            SyncWebSignIn(owner.engine).approve(code)
            flow.state.first { it == WebTabState.Ready }
        }
        tab.dailyRates(ClosedSources)
        return tab
    }

    private suspend fun joinedPhone(wrapApi: (SyncApi) -> SyncApi = { it }): TestClient {
        val phone = client("joined", wrapApi = wrapApi)
        phone.engine.join(server.url, owner.engine.createInvite().code, "Папа", "Galaxy")
        phone.dailyRates(archive)
        return phone
    }

    private suspend fun TestClient.figures(month: YearMonth): MonthFigures {
        val budget = (get<BudgetService>().observeMonth(month).first() as BudgetSnapshot.Ready).month as BudgetMonth.Active
        val book = (get<AnalyticsService>().observeBook().first() as AnalyticsState.Ready).book
        return MonthFigures(
            budgetSpentMinor = -budget.envelopes.sumOf { it.activity.total.amountMinor },
            budgetWarnings = budget.warnings.filter { it !is BudgetWarning.MissingRateForOperation || it.date.yearMonth == month },
            analyticsSpentMinor = book.incomeExpense(AnalyticsPeriod.Month(month)).totals.expense.amountMinor,
            analyticsWarnings = book.warnings.filter { it !is AnalyticsWarning.MissingRate || it.date.yearMonth == month },
        )
    }

    @Test
    fun `WHEN the web tab counts an old month with a dollar expense EXPECT the figures of the first phone`() = runBlocking {
        // Prepare
        ownerFamily()
        val tab = webTab()
        val expected = owner.figures(oldDay.yearMonth)

        // Do
        val actual = tab.figures(oldDay.yearMonth)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the web tab counts a recent month with a dollar expense EXPECT the figures of the first phone`() = runBlocking {
        // Prepare
        ownerFamily()
        val tab = webTab()
        val expected = owner.figures(recentDay.yearMonth)

        // Do
        val actual = tab.figures(recentDay.yearMonth)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the joined phone counts an old month with a dollar expense EXPECT the figures of the first phone`() = runBlocking {
        // Prepare
        ownerFamily()
        val phone = joinedPhone()
        val expected = owner.figures(oldDay.yearMonth)

        // Do
        val actual = phone.figures(oldDay.yearMonth)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the joined phone counts a recent month with a dollar expense EXPECT the figures of the first phone`() = runBlocking {
        // Prepare
        ownerFamily()
        val phone = joinedPhone()
        val expected = owner.figures(recentDay.yearMonth)

        // Do
        val actual = phone.figures(recentDay.yearMonth)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a phone with rates from before the history load refreshes EXPECT the old month counted as on the first phone`() = runBlocking {
        // Prepare
        ownerFamily(withHistory = false)
        val phone = joinedPhone()
        val incomplete = phone.figures(oldDay.yearMonth)
        server.refreshRates(serverSources)
        val first = owner.figures(oldDay.yearMonth)

        // Do
        phone.get<RatesRefresher>().refreshIfStale()
        val actual = (incomplete != first) to phone.figures(oldDay.yearMonth)

        // Check
        val expected = true to first
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the server loads history after a phone got rates EXPECT the phone receives only the new rows`() = runBlocking {
        // Prepare
        ownerFamily(withHistory = false)
        val requests = RatesRequests()
        val phone = joinedPhone(requests::wrap)
        val received = requests.pages.flatMap { it.second }.toSet()
        requests.pages.clear()
        server.refreshRates(serverSources)

        // Do
        phone.get<RatesRefresher>().refreshIfStale()
        val added = requests.pages.flatMap { it.second }
        val actual = Triple(requests.pages.first().first > 0, added.isNotEmpty(), added.filter { it in received })

        // Check
        val expected = Triple(true, true, emptyList<Pair<String, String>>())
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a phone takes the history from the server EXPECT nothing queued for the family`() = runBlocking {
        // Prepare
        ownerFamily(withHistory = false)
        val phone = joinedPhone()
        phone.engine.sync()
        server.refreshRates(serverSources)

        // Do
        phone.get<RatesRefresher>().refreshIfStale()
        phone.engine.capture()
        val queued = phone.database.syncQueries.countOutboxPending().executeAsOne()
        phone.engine.sync()
        val actual = queued to server.recordCount("EXCHANGE_RATE")

        // Check
        val expected = 0L to 0L
        assertEquals(expected, actual)
    }
}
