package app.moneytracker.imports.zenmoney.importer

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.database.DatabasePlatform
import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.database.databaseModule
import app.moneytracker.core.model.budget.AllocationChange
import app.moneytracker.core.model.common.ExternalRef
import app.moneytracker.core.model.common.ExternalSource
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.core.model.repository.BudgetRepository
import app.moneytracker.core.model.repository.CategoryRepository
import app.moneytracker.core.model.repository.OperationRepository
import app.moneytracker.core.model.repository.PayeeRepository
import app.moneytracker.core.model.repository.RecurringOperationRepository
import app.moneytracker.core.model.repository.SettingsRepository
import app.moneytracker.core.model.repository.TagRepository
import app.moneytracker.imports.zenmoney.dto.ZenAccount
import app.moneytracker.imports.zenmoney.dto.ZenAmount
import app.moneytracker.imports.zenmoney.dto.ZenBudget
import app.moneytracker.imports.zenmoney.dto.ZenInstrument
import app.moneytracker.imports.zenmoney.dto.ZenTag
import app.moneytracker.imports.zenmoney.dto.ZenTransaction
import app.moneytracker.imports.zenmoney.dto.ZenUser
import app.moneytracker.imports.zenmoney.dto.ZenmoneyDiff
import app.moneytracker.imports.zenmoney.mapper.DefaultZenmoneyMapper
import app.moneytracker.imports.zenmoney.model.EntityCounters
import app.moneytracker.imports.zenmoney.model.EntityKind
import app.moneytracker.imports.zenmoney.model.ImportReport
import app.moneytracker.imports.zenmoney.model.SkipReason
import app.moneytracker.imports.zenmoney.rates.UnavailableHistoricalRates
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import kotlinx.datetime.YearMonth
import org.koin.core.Koin
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

private val firstRunTime = Instant.parse("2026-12-01T08:00:00Z")
private val zenBudgetChanged = Instant.parse("2026-11-20T08:00:00Z").epochSeconds
private val amd = CurrencyCode("AMD")
private val november = YearMonth(2026, 11)
private val december = YearMonth(2026, 12)
private val january = YearMonth(2027, 1)

private val calendarMonthDiff = ZenmoneyDiff(
    instrument = listOf(ZenInstrument(1, "AMD")),
    user = listOf(ZenUser(id = 1, parent = null, currency = 1)),
    account = listOf(
        ZenAccount(
            id = "a-cash", title = "Cash", type = "cash", instrument = 1, inBalance = true,
            startBalance = ZenAmount("5000"), balance = ZenAmount("4690"),
        ),
    ),
    tag = listOf(ZenTag(id = "t-food", title = "Food", showOutcome = true)),
    budget = listOf(
        ZenBudget(
            tag = "t-food", date = "2026-11-01", income = ZenAmount("0"), outcome = ZenAmount("1000"),
            changed = zenBudgetChanged,
        ),
    ),
    transaction = listOf(
        ZenTransaction(
            id = "tx-october", date = "2026-10-03", income = ZenAmount("0"), outcome = ZenAmount("10"),
            incomeAccount = "a-cash", outcomeAccount = "a-cash", incomeInstrument = 1, outcomeInstrument = 1,
            tag = listOf("t-food"),
        ),
        ZenTransaction(
            id = "tx-period-start", date = "2026-11-27", income = ZenAmount("0"), outcome = ZenAmount("300"),
            incomeAccount = "a-cash", outcomeAccount = "a-cash", incomeInstrument = 1, outcomeInstrument = 1,
            tag = listOf("t-food"),
        ),
    ),
)

private val salaryPeriodDiff = calendarMonthDiff.copy(
    user = listOf(ZenUser(id = 1, parent = null, currency = 1, monthStartDay = 26)),
)

private val overspentDiff = salaryPeriodDiff.copy(
    transaction = salaryPeriodDiff.transaction + ZenTransaction(
        id = "tx-period-big", date = "2026-11-28", income = ZenAmount("0"), outcome = ZenAmount("900"),
        incomeAccount = "a-cash", outcomeAccount = "a-cash", incomeInstrument = 1, outcomeInstrument = 1,
        tag = listOf("t-food"),
    ),
)

private val threeRowsCalendarDiff = calendarMonthDiff.copy(
    budget = listOf(
        ZenBudget(
            tag = "t-food", date = "2026-10-01", income = ZenAmount("0"), outcome = ZenAmount("500"),
            changed = zenBudgetChanged,
        ),
        ZenBudget(
            tag = "t-food", date = "2026-11-01", income = ZenAmount("0"), outcome = ZenAmount("1000"),
            changed = zenBudgetChanged,
        ),
        ZenBudget(
            tag = "t-food", date = "2026-12-01", income = ZenAmount("0"), outcome = ZenAmount("400"),
            changed = zenBudgetChanged,
        ),
    ),
)

private val threeRowsSalaryDiff = threeRowsCalendarDiff.copy(user = salaryPeriodDiff.user)

private val lateOperationDiff = salaryPeriodDiff.copy(
    transaction = salaryPeriodDiff.transaction + ZenTransaction(
        id = "tx-late", date = "2026-11-29", changed = (firstRunTime + 20.hours).epochSeconds,
        income = ZenAmount("0"), outcome = ZenAmount("100"),
        incomeAccount = "a-cash", outcomeAccount = "a-cash", incomeInstrument = 1, outcomeInstrument = 1,
        tag = listOf("t-food"),
    ),
)

class BudgetPeriodImportTest {
    private var now = firstRunTime
    private val clock = object : Clock {
        override fun now(): Instant = now
    }
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = Dispatchers.Unconfined
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MoneyTrackerDatabase.Schema,
        )
    }
    private val application = koinApplication {
        modules(databaseModule(platform), module { single<Clock> { clock } })
    }
    private val koin: Koin = application.koin

    @AfterTest
    fun tearDown() {
        application.close()
    }

    private val budget get() = koin.get<BudgetRepository>()

    private suspend fun foodAmount(month: YearMonth): Money? =
        budget.observeAllocations(month, month).first().singleOrNull()?.amount

    private suspend fun foodId() = assertNotNull(
        koin.get<CategoryRepository>().findByExternalRef(ExternalRef(ExternalSource.ZENMONEY, "t-food")),
    ).id

    private suspend fun runImport(diff: ZenmoneyDiff): ImportReport = DefaultZenmoneyImporter(
        DefaultZenmoneyMapper(),
        koin.get<AccountRepository>(),
        koin.get<CategoryRepository>(),
        koin.get<TagRepository>(),
        koin.get<PayeeRepository>(),
        koin.get<RecurringOperationRepository>(),
        koin.get<OperationRepository>(),
        koin.get<BudgetRepository>(),
        koin.get<SettingsRepository>(),
        UnavailableHistoricalRates,
        clock,
        TimeZone.UTC,
    ).import(diff, emptySet()) {}

    @Test
    fun `WHEN plan of start month imported EXPECT spending of period before month taken off`() = runTest {
        // Prepare
        val expected = Money(70_000, amd)

        // Do
        runImport(salaryPeriodDiff)
        val actual = foodAmount(december)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN period spending before month exceeds plan EXPECT zero allocation`() = runTest {
        // Prepare
        val expected = Money(0, amd)

        // Do
        runImport(overspentDiff)
        val actual = foodAmount(december)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN plan of month after start imported EXPECT it moved whole`() = runTest {
        // Prepare
        val expected = Money(40_000, amd)

        // Do
        runImport(threeRowsSalaryDiff)
        val actual = foodAmount(january)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN same diff imported a day later EXPECT no allocation updated`() = runTest {
        // Prepare
        runImport(threeRowsSalaryDiff)
        now = firstRunTime + 1.days
        val expected = 0

        // Do
        val actual = runImport(threeRowsSalaryDiff).entities.getValue(EntityKind.ALLOCATION).updated

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN same diff imported a day later EXPECT no local edit newer reported`() = runTest {
        // Prepare
        runImport(threeRowsSalaryDiff)
        now = firstRunTime + 1.days
        val expected = 0

        // Do
        val actual = runImport(threeRowsSalaryDiff).entities.getValue(EntityKind.ALLOCATION)
            .skipped[SkipReason.LOCAL_EDIT_NEWER] ?: 0

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN start month allocation changed here EXPECT our value kept on next import`() = runTest {
        // Prepare
        runImport(salaryPeriodDiff)
        now = firstRunTime + 6.hours
        budget.setAllocations(listOf(AllocationChange(foodId(), december, Money(90_000, amd))))
        now = firstRunTime + 1.days
        val expected = Money(90_000, amd)

        // Do
        runImport(salaryPeriodDiff)
        val actual = foodAmount(december)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN plan imported earlier without month shift EXPECT its old month cleared`() = runTest {
        // Prepare
        runImport(calendarMonthDiff)
        now = firstRunTime + 1.days
        val expected = Money(0, amd)

        // Do
        runImport(salaryPeriodDiff)
        val actual = foodAmount(november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN plan imported earlier without month shift EXPECT start month gets plan minus period spending`() = runTest {
        // Prepare
        runImport(calendarMonthDiff)
        now = firstRunTime + 1.days
        val expected = Money(70_000, amd)

        // Do
        runImport(salaryPeriodDiff)
        val actual = foodAmount(december)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN plans imported earlier without month shift EXPECT old month gets plan of previous period`() = runTest {
        // Prepare
        runImport(threeRowsCalendarDiff)
        now = firstRunTime + 1.days
        val expected = Money(50_000, amd)

        // Do
        runImport(threeRowsSalaryDiff)
        val actual = foodAmount(november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN allocation of old import changed here EXPECT it kept after month shift`() = runTest {
        // Prepare
        runImport(calendarMonthDiff)
        now = firstRunTime + 6.hours
        budget.setAllocations(listOf(AllocationChange(foodId(), november, Money(12_345, amd))))
        now = firstRunTime + 1.days
        val expected = Money(12_345, amd)

        // Do
        runImport(salaryPeriodDiff)
        val actual = foodAmount(november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN lead in operation arrives after import EXPECT start month allocation recalculated`() = runTest {
        // Prepare
        runImport(salaryPeriodDiff)
        now = firstRunTime + 1.days
        val expected = Money(60_000, amd)

        // Do
        runImport(lateOperationDiff)
        val actual = foodAmount(december)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN start month allocation changed here after late lead in operation EXPECT our value kept`() = runTest {
        // Prepare
        runImport(salaryPeriodDiff)
        now = firstRunTime + 22.hours
        budget.setAllocations(listOf(AllocationChange(foodId(), december, Money(90_000, amd))))
        now = firstRunTime + 1.days
        val expected = Money(90_000, amd)

        // Do
        runImport(lateOperationDiff)
        val actual = foodAmount(december)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN plan imported earlier without month shift EXPECT new month created and old month updated`() = runTest {
        // Prepare
        runImport(calendarMonthDiff)
        now = firstRunTime + 1.days
        val expected = EntityCounters(created = 1, updated = 1)

        // Do
        val actual = runImport(salaryPeriodDiff).entities.getValue(EntityKind.ALLOCATION)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN plans imported earlier without month shift EXPECT start month gets its period plan minus spending`() = runTest {
        // Prepare
        runImport(threeRowsCalendarDiff)
        now = firstRunTime + 1.days
        val expected = Money(70_000, amd)

        // Do
        runImport(threeRowsSalaryDiff)
        val actual = foodAmount(december)

        // Check
        assertEquals(expected, actual)
    }
}
