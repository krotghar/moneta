package app.moneta.connector

import app.moneta.connector.replica.Replica
import app.moneta.connector.replica.Replicas
import app.moneta.connector.tool.ReplayGuard
import app.moneta.connector.tool.ToolRunner
import app.moneta.connector.tool.readTool
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.AnalyticsService
import app.moneta.core.analytics.AnalyticsState
import app.moneta.core.analytics.AnalyticsWarning
import app.moneta.core.analytics.report.incomeExpense
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.budget.BudgetWarning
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
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.rates.RatesCalendar
import app.moneta.core.rates.source.FetchedRate
import app.moneta.core.rates.source.MarketRatesSource
import app.moneta.core.rates.source.OfficialRatesSource
import app.moneta.core.rates.source.OfficialSnapshot
import app.moneta.core.rates.source.RatesSourceException
import app.moneta.server.connector.ServerConnectorBackend
import app.moneta.server.db.Db
import app.moneta.server.db.update
import app.moneta.server.rates.RatesJob
import app.moneta.server.rates.RatesRepository
import app.moneta.server.rates.RatesSources
import app.moneta.server.sync.SyncService
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.yearMonth
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.koin.core.Koin
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Duration

private val USD = CurrencyCode("USD")

/** Архив банка: у каждого дня свой курс. */
private class BankArchive(private val today: LocalDate) : OfficialRatesSource {
    fun rateOn(date: LocalDate): Int = (380 + date.toEpochDays() % 40).toInt()

    override suspend fun latest() = OfficialSnapshot(today, listOf(rate(today)))

    override suspend fun range(currencies: Set<CurrencyCode>, from: LocalDate, to: LocalDate): List<FetchedRate> =
        if (USD !in currencies) emptyList()
        else generateSequence(from) { it.plus(1, DateTimeUnit.DAY) }.takeWhile { it <= to }.map(::rate).toList()

    private fun rate(date: LocalDate) = FetchedRate(USD, date, FixedDecimal.parse(rateOn(date).toString()))
}

private object ClosedMarket : MarketRatesSource {
    override suspend fun latest(currency: CurrencyCode): FetchedRate = throw RatesSourceException("closed")
}

/** Расходы месяца по бюджету и по аналитике; предупреждения — суммы, выпавшие без курса. */
private suspend fun Koin.figures(month: YearMonth): JsonObject {
    val budget = (get<BudgetService>().observeMonth(month).first() as BudgetSnapshot.Ready).month as BudgetMonth.Active
    val book = (get<AnalyticsService>().observeBook().first() as AnalyticsState.Ready).book
    return buildJsonObject {
        put("budget", -budget.envelopes.sumOf { it.activity.total.amountMinor })
        put("analytics", book.incomeExpense(AnalyticsPeriod.Month(month)).totals.expense.amountMinor)
        put("budget_missing", budget.warnings.count { it is BudgetWarning.MissingRateForOperation && it.date.yearMonth == month })
        put("analytics_missing", book.warnings.count { it is AnalyticsWarning.MissingRate && it.date.yearMonth == month })
    }
}

/** Старая долларовая трата: у телефона вся история курсов своя, реплика получает её только с сервера. */
class OldRatesReplicaTest {
    private val clock = Clock.System
    private val today = RatesCalendar.today(clock)
    private val oldDay = today.minus(2, DateTimeUnit.YEAR)
    private val archive = BankArchive(today)
    private val postgres = EmbeddedPostgres.builder().start()
    private val db = Db(postgres.postgresDatabase.also(Db::migrate))
    private val rates = RatesRepository(db)
    private val job = RatesJob(RatesSources(archive, ClosedMarket, emptyList()), rates, db, clock, historyPause = Duration.ZERO)
    private val backend = ServerConnectorBackend(db, SyncService(db, clock), rates)
    private val replicas = Replicas(backend, clock)
    private val runner = ToolRunner(replicas, ReplayGuard(clock), clock)
    private val claude = principal()
    private val phone = ConnectorPrincipal(claude.familyId, claude.memberId, UUID.randomUUID())
    private val tool = readTool("month", "Месяц", "Тестовый месяц") { koin.figures(oldDay.yearMonth) }

    @AfterTest
    fun tearDown() = runBlocking {
        replicas.close()
        postgres.close()
    }

    private suspend fun onPhone(block: suspend (Replica) -> JsonObject): JsonObject {
        db.tx { c ->
            c.update("insert into family (id, name, created_at) values (?, 'Семья', now())", phone.familyId)
            c.update("insert into member (id, family_id, name, role, created_at) values (?, ?, 'Участник', 'OWNER', now())", phone.memberId, phone.familyId)
            listOf(phone, claude).forEach {
                c.update(
                    "insert into device (id, family_id, member_id, name, token_hash, created_at) values (?, ?, ?, 'Устройство', ?, now())",
                    it.deviceId, it.familyId, it.memberId, UUID.randomUUID().toString().toByteArray(),
                )
            }
        }
        return replicas.use(phone) { it.refresh(); block(it) }
    }

    private suspend fun spendOldDollars(replica: Replica): JsonObject {
        val koin = replica.koin
        koin.get<SettingsRepository>().setMainCurrency(AMD)
        koin.get<SettingsRepository>().setBudgetStartMonth(oldDay.yearMonth)
        val card = koin.get<AccountRepository>().create(
            AccountInput("Доллары", AccountType.CARD, USD, inBudget = true, archived = false, 0, oldDay.minus(1, DateTimeUnit.MONTH), loanTerms = null),
        )
        val travel = koin.get<CategoryRepository>().create(CategoryInput(null, "Поездки", CategoryKind.EXPENSE, false, null, null))
        koin.get<OperationRepository>().create(OperationInput(oldDay, OperationDetails.Expense(card, 100_00, travel, null), null, emptySet()))
        koin.get<ExchangeRateRepository>().upsertAll(
            archive.range(setOf(USD), oldDay.minus(1, DateTimeUnit.MONTH), today).map { ExchangeRateInput(it.date, USD, AMD, it.perUnit, RateSource.CBA) },
        )
        replica.send()
        return koin.figures(oldDay.yearMonth)
    }

    @Test
    fun `WHEN Claude counts an old month with a dollar expense EXPECT the figures of the phone`() = runBlocking {
        // Prepare
        val onPhone = onPhone(::spendOldDollars)
        job.cycle()
        val spent = 100_00L * archive.rateOn(oldDay)
        val figures = buildJsonObject {
            put("budget", spent)
            put("analytics", spent)
            put("budget_missing", 0)
            put("analytics_missing", 0)
        }
        val expected = listOf(figures, figures)

        // Do
        val reply = runner.call(claude, tool, null).reply()
        val actual = listOf(onPhone, reply.json)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the server loads the history after a call EXPECT the next call counts the old month`() = runBlocking {
        // Prepare
        val onPhone = onPhone(::spendOldDollars)
        job.refresh()
        val before = runner.call(claude, tool, null).reply().json
        job.cycle()
        val expected = listOf("1", onPhone)

        // Do
        val after = runner.call(claude, tool, null).reply().json
        val actual = listOf(before.getValue("analytics_missing").toString(), after)

        // Check
        assertEquals(expected, actual)
    }
}
