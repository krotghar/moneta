package app.moneytracker.core.analytics

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.analytics.report.summary
import app.moneytracker.core.budget.RateTable
import app.moneytracker.core.database.DatabasePlatform
import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.database.databaseModule
import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.account.AccountInput
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.budget.BudgetAllocation
import app.moneytracker.core.model.budget.BudgetAllocationId
import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.category.CategoryInput
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.core.model.common.AuthorId
import app.moneytracker.core.model.common.RecordMeta
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.NewOperation
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.core.model.operation.OperationInput
import app.moneytracker.core.model.rate.ExchangeRate
import app.moneytracker.core.model.rate.ExchangeRateId
import app.moneytracker.core.model.rate.RateSource
import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.core.model.repository.BudgetRepository
import app.moneytracker.core.model.repository.CategoryRepository
import app.moneytracker.core.model.repository.ExchangeRateRepository
import app.moneytracker.core.model.repository.HiddenRecurringPatternRepository
import app.moneytracker.core.model.repository.OperationRepository
import app.moneytracker.core.model.repository.RecurringOperationRepository
import app.moneytracker.core.model.repository.SettingsRepository
import app.moneytracker.core.model.repository.TagRepository
import app.moneytracker.core.model.tag.TagId
import app.moneytracker.core.model.tag.TagInput
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val perfToday = LocalDate(2026, 11, 18)
private val perfStart = LocalDate(2019, 1, 1)
private val perfMeta = RecordMeta(
    Instant.fromEpochMilliseconds(1_700_000_000_000), Instant.fromEpochMilliseconds(1_700_000_000_000), null,
    AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa")),
)

private const val TOTAL_OPERATIONS = 20_000
private const val SUBSCRIPTIONS = 15
private const val E2E_OPERATIONS = 7_000

private val budgetCards = (11L..14L).map { AccountId(Uuid.fromLongs(0, it)) }
private val usdSavingsId = AccountId(Uuid.fromLongs(0, 15))
private val depositId = AccountId(Uuid.fromLongs(0, 16))
private val loanId = AccountId(Uuid.fromLongs(0, 17))
private val salaryId = CategoryId(Uuid.fromLongs(0, 200))
private val parentIds = (0 until 10).map { CategoryId(Uuid.fromLongs(0, 100L + it)) }
private val childIds = (0 until 30).map { CategoryId(Uuid.fromLongs(0, 120L + it)) }
private val expenseIds = parentIds + childIds
private val tagIds = (0 until 8).map { TagId(Uuid.fromLongs(0, 300L + it)) }

private fun account(id: AccountId, type: AccountType, currency: CurrencyCode, inBudget: Boolean) =
    Account(id, "A", type, currency, inBudget, false, Money(1_000_000, currency), perfStart, null, null, perfMeta)

private val perfAccounts = budgetCards.map { account(it, AccountType.CARD, AMD, true) } + listOf(
    account(usdSavingsId, AccountType.BANK_ACCOUNT, USD, false),
    account(depositId, AccountType.DEPOSIT, AMD, false),
    account(loanId, AccountType.LOAN, AMD, false),
)
private val perfCategories = parentIds.mapIndexed { index, id ->
    Category(id, null, "P$index", CategoryKind.EXPENSE, false, false, null, null, null, perfMeta)
} + childIds.mapIndexed { index, id ->
    Category(id, parentIds[index / 3], "C$index", CategoryKind.EXPENSE, false, false, null, null, null, perfMeta)
} + Category(salaryId, null, "Salary", CategoryKind.INCOME, false, false, null, null, null, perfMeta)

private val daysInHistory = perfStart.daysUntil(perfToday.plus(-1, DateTimeUnit.DAY)) + 1

private val perfRates = (0 until daysInHistory).mapNotNull { offset ->
    val date = perfStart.plus(offset, DateTimeUnit.DAY)
    if (date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY) {
        null
    } else {
        ExchangeRate(
            ExchangeRateId(Uuid.fromLongs(1, offset.toLong())), date, USD, AMD,
            FixedDecimal.parse("${380 + offset % 40}"), RateSource.CBA, perfMeta,
        )
    }
}

private val perfAllocations = (0 until 95).flatMap { monthIndex ->
    val month = YearMonth(2019 + monthIndex / 12, monthIndex % 12 + 1)
    parentIds.mapIndexed { index, id ->
        BudgetAllocation(BudgetAllocationId(Uuid.fromLongs(2, monthIndex * 10L + index)), id, month, Money(5_000_000, AMD), null, perfMeta)
    }
}

/** 20 000 operations over almost eight years: expenses, refunds, transfers, salary and 15 monthly subscriptions. */
private val perfOperations: List<Operation> = run {
    val random = Random(34)
    val result = ArrayList<Operation>(TOTAL_OPERATIONS)
    var next = 0L
    fun operation(date: LocalDate, details: OperationDetails, comment: String?, tags: Set<TagId>) = Operation(
        OperationId(Uuid.fromLongs(3, next++)), date, details, comment, tags, null, null, null, perfMeta,
    )
    for (subscription in 0 until SUBSCRIPTIONS) {
        for (monthIndex in 0 until 95) {
            val date = LocalDate(2019 + monthIndex / 12, monthIndex % 12 + 1, 3 + subscription)
            if (date >= perfToday) continue
            result += operation(
                date, OperationDetails.Expense(budgetCards[0], 150_000L + subscription * 10_000L, parentIds[subscription % 10], null),
                "subscription $subscription", emptySet(),
            )
        }
    }
    while (result.size < TOTAL_OPERATIONS) {
        val date = perfStart.plus(random.nextInt(daysInHistory + 18), DateTimeUnit.DAY)
        if (date > perfToday) continue
        val card = budgetCards[random.nextInt(budgetCards.size)]
        val amount = 50_000L + random.nextInt(5_000_000)
        val kind = random.nextDouble()
        val details = when {
            kind < 0.05 -> OperationDetails.Income(card, amount, expenseIds[random.nextInt(expenseIds.size)], null)
            kind < 0.08 -> when (random.nextInt(4)) {
                0 -> OperationDetails.Transfer(card, amount, depositId, amount, null)
                1 -> OperationDetails.Transfer(depositId, amount, card, amount, null)
                2 -> OperationDetails.Transfer(card, amount, loanId, amount, null)
                else -> OperationDetails.Transfer(card, amount, usdSavingsId, maxOf(1L, amount / 400), null)
            }
            kind < 0.12 -> OperationDetails.Income(card, amount * 10, salaryId, null)
            else -> OperationDetails.Expense(card, amount, expenseIds[random.nextInt(expenseIds.size)], null)
        }
        val tags = if (random.nextDouble() < 0.2) setOf(tagIds[random.nextInt(tagIds.size)]) else emptySet()
        result += operation(date, details, if (random.nextDouble() < 0.3) "note ${random.nextInt(50)}" else null, tags)
    }
    result
}

private val perfInput = AnalyticsInput(
    mainCurrency = AMD,
    budgetStartMonth = YearMonth(2019, 1),
    accounts = perfAccounts,
    categories = perfCategories,
    operations = perfOperations,
    allocations = perfAllocations,
    recurringOperations = emptyList(),
    hiddenPatterns = emptySet(),
    rates = RateTable(perfRates, AMD),
    today = perfToday,
)

private fun median(values: LongArray): Double = values.sorted()[values.size / 2] / 1_000_000.0

class AnalyticsPerformanceTest {
    private val perfPlatform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = Dispatchers.Unconfined
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MoneyTrackerDatabase.Schema,
        )
    }
    private val application = koinApplication { modules(databaseModule(perfPlatform)) }

    @AfterTest
    fun tearDown() {
        application.close()
    }

    @Test
    fun `WHEN book of 20000 operations built and summarized EXPECT category total equal to a plain loop`() {
        // Prepare
        val period = AnalyticsPeriod.Month(YearMonth(2026, 11))
        val budget = budgetCards.toSet()
        val expenseCategories = expenseIds.toSet()
        val expected = perfOperations.filter { it.date >= LocalDate(2026, 11, 1) && it.date <= perfToday }.sumOf { operation ->
            when (val details = operation.details) {
                is OperationDetails.Expense -> if (details.accountId in budget) details.amountMinor else 0L
                is OperationDetails.Income -> if (details.accountId in budget && details.categoryId in expenseCategories) -details.amountMinor else 0L
                is OperationDetails.Transfer ->
                    if (details.fromAccountId in budget && details.toAccountId !in budget) details.fromAmountMinor else 0L
                is OperationDetails.Debt -> 0L
            }
        }
        repeat(5) { AnalyticsBook.build(perfInput).summary(period) }
        val builds = LongArray(10)
        val summaries = LongArray(10)
        var summary = AnalyticsBook.build(perfInput).summary(period)

        // Do
        for (run in 0 until 10) {
            val started = System.nanoTime()
            val book = AnalyticsBook.build(perfInput)
            val built = System.nanoTime()
            summary = book.summary(period)
            val done = System.nanoTime()
            builds[run] = built - started
            summaries[run] = done - built
        }
        println(
            "ANALYTICS_PERF ops=${perfOperations.size} years=7.9 currencies=AMD+USD(rates) " +
                "build=${"%.1f".format(median(builds))}ms summary=${"%.1f".format(median(summaries))}ms " +
                "jvm=${System.getProperty("java.vm.name")} ${System.getProperty("java.version")} " +
                "os=${System.getProperty("os.name")} ${System.getProperty("os.arch")} cpus=${Runtime.getRuntime().availableProcessors()}",
        )
        val actual = summary.categories.total.amountMinor

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN 7000 operations stored EXPECT the service emits the book`() = runBlocking {
        // Prepare
        val settings = application.koin.get<SettingsRepository>()
        val accounts = application.koin.get<AccountRepository>()
        val categories = application.koin.get<CategoryRepository>()
        val tags = application.koin.get<TagRepository>()
        val operations = application.koin.get<OperationRepository>()
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(YearMonth(2019, 1))
        val random = Random(34)
        val parents = parentIds.indices.map { categories.create(CategoryInput(null, "P$it", CategoryKind.EXPENSE, false, null, null)) }
        val children = childIds.indices.map { categories.create(CategoryInput(parents[it / 3], "C$it", CategoryKind.EXPENSE, false, null, null)) }
        val storedTags = tagIds.indices.map { tags.create(TagInput("T$it", false)) }
        val cards = (0 until 4).map {
            accounts.create(AccountInput("Card $it", AccountType.CARD, AMD, true, false, 1_000_000, perfStart, null))
        }
        val items = (0 until E2E_OPERATIONS).map {
            val date = perfStart.plus(random.nextInt(daysInHistory), DateTimeUnit.DAY)
            val category = (parents + children)[random.nextInt(40)]
            NewOperation(
                OperationInput(
                    date, OperationDetails.Expense(cards[random.nextInt(4)], 50_000L + random.nextInt(5_000_000), category, null),
                    null, if (random.nextDouble() < 0.2) setOf(storedTags[random.nextInt(8)]) else emptySet(),
                ),
                null, null, null,
            )
        }
        operations.createAll(items)
        val service = AnalyticsService(
            settings = settings,
            accounts = accounts,
            categories = categories,
            operations = operations,
            budget = application.koin.get<BudgetRepository>(),
            recurring = application.koin.get<RecurringOperationRepository>(),
            hidden = application.koin.get<HiddenRecurringPatternRepository>(),
            rates = application.koin.get<ExchangeRateRepository>(),
            today = { flowOf(perfToday) },
            computeDispatcher = Dispatchers.Default,
        )
        val expected = E2E_OPERATIONS

        // Do
        val started = System.nanoTime()
        val state = service.observeBook().first { it is AnalyticsState.Ready }
        val elapsed = (System.nanoTime() - started) / 1_000_000
        println("ANALYTICS_PERF_E2E ops=$E2E_OPERATIONS firstBook=${elapsed}ms")
        assertIs<AnalyticsState.Ready>(state)
        val actual = state.book.flows.size

        // Check
        assertEquals(expected, actual)
    }
}
