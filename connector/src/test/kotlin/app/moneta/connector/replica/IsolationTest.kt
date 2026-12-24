package app.moneta.connector.replica

import app.moneta.connector.AMD
import app.moneta.connector.ConnectorPrincipal
import app.moneta.connector.FakeBackend
import app.moneta.connector.Harness
import app.moneta.connector.TestClock
import app.moneta.connector.accountInput
import app.moneta.connector.principal
import app.moneta.core.analytics.AnalyticsService
import app.moneta.core.analytics.AnalyticsState
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AppCalendar
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.rates.RateConverter
import app.moneta.sync.protocol.api.OfficialRateDto
import app.moneta.sync.protocol.api.OfficialRateSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.todayIn
import kotlinx.datetime.yearMonth
import org.koin.core.Koin
import org.koin.core.annotation.KoinInternalApi
import org.koin.core.definition.Kind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock

private val USD = CurrencyCode("USD")
private const val ROUNDS = 15

/** Две семьи с одинаковыми названиями, но разными суммами и курсами. */
class IsolationTest {
    private val clock = TestClock()
    private val backend = FakeBackend(clock)
    private val harness = Harness(clock, backend)
    private val first = principal()
    private val second = principal()
    private val today = clock.todayIn(AppCalendar.timeZone)

    private suspend fun seedFamily(principal: ConnectorPrincipal, spent: Long, dollarRate: Long) {
        backend.rates[principal.familyId] =
            listOf(OfficialRateDto(today.toString(), "USD", dollarRate * 10_000_000_000, OfficialRateSource.CBA, clock.millis))
        harness.seed(principal) { koin ->
            val settings = koin.get<SettingsRepository>()
            settings.setMainCurrency(AMD)
            settings.setBudgetStartMonth(today.yearMonth)
            val accounts = koin.get<AccountRepository>()
            val wallet = accounts.create(accountInput("Кошелёк", 1_000_000))
            val dollars = accounts.create(accountInput("Доллары", 100_000, USD))
            val food = koin.get<CategoryRepository>()
                .create(CategoryInput(null, "Продукты", CategoryKind.EXPENSE, archived = false, color = null, icon = null))
            val operations = koin.get<OperationRepository>()
            val expense = OperationDetails.Expense(wallet, spent, food, null)
            operations.create(OperationInput(today, expense, null, emptySet()))
            val foreign = OperationDetails.Expense(dollars, 100, food, null)
            operations.create(OperationInput(today, foreign, null, emptySet()))
        }
    }

    /** Остатки, расход по бюджету, расходы по аналитике и курс — всё, что считают сервисы реплики. */
    private suspend fun figures(koin: Koin): List<Any> {
        val balances = koin.get<AccountRepository>().observeBalances(today).first().map { it.balance.amountMinor }.sorted()
        val budget = koin.get<BudgetService>().observeMonth(today.yearMonth).first() as BudgetSnapshot.Ready
        val activity = (budget.month as BudgetMonth.Active).envelopes.sumOf { it.activity.total.amountMinor }
        val book = (koin.get<AnalyticsService>().observeBook().first() as AnalyticsState.Ready).book
        val analytics = book.flows.sumOf { it.amount.amountMinor }
        val converted = koin.get<RateConverter>().convert(Money(100, USD), AMD, today)
        return listOf(balances, activity, analytics, converted.toString())
    }

    @OptIn(KoinInternalApi::class)
    @Test
    fun `WHEN two replicas are alive EXPECT them to share no singleton but the clock`() = runBlocking {
        // Prepare
        val expected = listOf(Clock::class.qualifiedName)

        // Do
        val actual = harness.replicas.use(first) { one ->
            harness.replicas.use(second) { two ->
                one.koin.instanceRegistry.instances.values.map { it.beanDefinition }
                    .filter { it.kind == Kind.Singleton }
                    .distinct()
                    .filter { one.koin.get<Any>(it.primaryType, it.qualifier) === two.koin.get<Any>(it.primaryType, it.qualifier) }
                    .map { it.primaryType.qualifiedName }
            }
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two families are computed in turns and at once EXPECT each to get only its own figures`() =
        runBlocking(Dispatchers.Default) {
            // Prepare
            seedFamily(first, spent = 1_000, dollarRate = 400)
            seedFamily(second, spent = 7_000, dollarRate = 500)
            suspend fun compute(principal: ConnectorPrincipal) = harness.replicas.use(principal) {
                it.refresh()
                figures(it.koin)
            }
            val own = listOf(compute(first), compute(second))
            val expected = listOf(
                listOf(999_000L, -41_000L, 41_000L),
                listOf(993_000L, -57_000L, 57_000L),
                List(ROUNDS) { own }.flatten(),
            )

            // Do
            val rounds = List(ROUNDS) { listOf(async { compute(first) }, async { compute(second) }) }.flatten().awaitAll()
            val actual = own.map { figures -> listOf((figures[0] as List<*>).last(), figures[1], figures[2]) } + listOf(rounds)

            // Check
            assertEquals(expected, actual)
        }
}
