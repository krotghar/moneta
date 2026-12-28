package app.moneta.imports.zenmoney.importer

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.budget.AllocationChange
import app.moneta.core.model.budget.BudgetSettings
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.ExternalSource
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.NewOperation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.RecurringPlan
import app.moneta.core.model.tag.TagInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.BudgetRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.imports.zenmoney.ZenmoneyMapper
import app.moneta.imports.zenmoney.dto.ZenmoneyDiff
import app.moneta.imports.zenmoney.model.EntityKind
import app.moneta.imports.zenmoney.model.ImportProgress
import app.moneta.imports.zenmoney.model.ImportReport
import app.moneta.imports.zenmoney.model.ImportStage
import app.moneta.imports.zenmoney.model.MappedAccount
import app.moneta.imports.zenmoney.model.MappedAllocation
import app.moneta.imports.zenmoney.model.MappedCategory
import app.moneta.imports.zenmoney.model.MappedDeletedOperation
import app.moneta.imports.zenmoney.model.MappedDetails
import app.moneta.imports.zenmoney.model.MappedImport
import app.moneta.imports.zenmoney.model.MappedLabel
import app.moneta.imports.zenmoney.model.MappedOperation
import app.moneta.imports.zenmoney.model.MappedPayee
import app.moneta.imports.zenmoney.model.MappedRecurring
import app.moneta.imports.zenmoney.model.PayeeRef
import app.moneta.imports.zenmoney.model.RecurringCandidate
import app.moneta.imports.zenmoney.model.SkipReason
import app.moneta.imports.zenmoney.rates.HistoricalRatesLoader
import app.moneta.imports.zenmoney.rates.RatesLoadResult
import app.moneta.imports.zenmoney.rates.UnavailableHistoricalRates
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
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
import kotlin.test.assertNull
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")

private val importTime = Instant.parse("2026-11-30T10:00:00Z")
private val zenOld = Instant.parse("2026-11-01T00:00:00Z")
private val operationDate = LocalDate(2026, 11, 10)
private val october = YearMonth(2026, 10)
private val november = YearMonth(2026, 11)

private val cashInput = AccountInput("Cash", AccountType.CASH, AMD, true, false, 100_000, LocalDate(2026, 1, 1), null)
private val usdInput = AccountInput("Dollars", AccountType.BANK_ACCOUNT, USD, true, false, 0, LocalDate(2026, 1, 1), null)
private val cashAccount = MappedAccount("acc-cash", cashInput, Money(240_000, AMD), zenOld)
private val usdAccount = MappedAccount("acc-usd", usdInput, Money(100, USD), zenOld)

private val depositInput = AccountInput("Deposit", AccountType.DEPOSIT, AMD, false, false, 0, LocalDate(2026, 1, 1), null)
private val offBudgetCardInput = AccountInput("Savings card", AccountType.CARD, AMD, false, false, 0, LocalDate(2026, 1, 1), null)
private val loanInput = AccountInput("Loan", AccountType.LOAN, AMD, false, false, 0, LocalDate(2026, 1, 1), null)
private val depositAccount = MappedAccount("acc-deposit", depositInput, Money(0, AMD), zenOld)
private val offBudgetCardAccount = MappedAccount("acc-card", offBudgetCardInput, Money(0, AMD), zenOld)
private val loanAccount = MappedAccount("acc-loan", loanInput, Money(0, AMD), zenOld)

private val foodCategory = MappedCategory("cat-food", null, "Food", CategoryKind.EXPENSE, false, null, null, zenOld)
private val cafeCategory = MappedCategory("cat-cafe", "cat-food", "Cafe", CategoryKind.EXPENSE, false, null, null, zenOld)
private val salaryCategory = MappedCategory("cat-salary", null, "Salary", CategoryKind.INCOME, false, null, null, zenOld)

private val tripLabel = MappedLabel("lbl-trip", "Trip", false, zenOld)
private val shopPayee = MappedPayee(PayeeRef.Merchant("m-shop"), "Shop", zenOld)
private val employerPayee = MappedPayee(PayeeRef.Name("Employer"), "Employer", zenOld)

private val expenseOperation = MappedOperation(
    zenId = "op-expense",
    date = operationDate,
    details = MappedDetails.Expense("acc-cash", 15_000, "cat-cafe", PayeeRef.Merchant("m-shop")),
    comment = "lunch",
    labelZenIds = listOf("lbl-trip"),
    originalPayee = "SHOP 123",
    recurringZenId = "rem-rent",
    zenCreated = zenOld,
    zenChanged = zenOld,
)
private val expenseInDollars = expenseOperation.copy(
    details = MappedDetails.Expense("acc-cash", 15_000, "cat-cafe", PayeeRef.Merchant("m-shop"), Money(4_200, USD)),
)
private val incomeOperation = expenseOperation.copy(
    zenId = "op-income",
    details = MappedDetails.Income("acc-cash", 200_000, "cat-salary", PayeeRef.Name("Employer")),
    comment = null,
    labelZenIds = emptyList(),
    originalPayee = null,
    recurringZenId = null,
)
private val transferOperation = incomeOperation.copy(
    zenId = "op-transfer",
    details = MappedDetails.Transfer("acc-cash", 40_000, "acc-usd", 100, null),
)
private val debtOperation = incomeOperation.copy(
    zenId = "op-debt",
    details = MappedDetails.Debt("acc-cash", 5_000, DebtDirection.GIVEN, PayeeRef.Merchant("m-shop")),
)

private val cafeOctoberAllocation = MappedAllocation("cat-cafe", october, Money(30_000, AMD), "cat-cafe|2026-10-01", zenOld)
private val cafeNovemberAllocation = MappedAllocation("cat-cafe", november, Money(50_000, AMD), "cat-cafe|2026-11-01", zenOld)

private val zenZeroed = Instant.parse("2026-11-30T12:00:00Z")
private val cafeOctoberZeroed = cafeOctoberAllocation.copy(
    amount = Money(0, AMD), zenChanged = zenZeroed, zeroSkipReason = SkipReason.BUDGET_ZERO,
)
private val cafeNovemberZeroed = cafeNovemberAllocation.copy(
    amount = Money(0, AMD), zenChanged = zenZeroed, zeroSkipReason = SkipReason.BUDGET_ZERO,
)

private val rentRecurring = MappedRecurring(
    zenId = "rem-rent",
    details = MappedDetails.Expense("acc-cash", 15_000, "cat-cafe", null),
    comment = "rent",
    rule = RecurrenceRule(LocalDate(2026, 12, 1), null, PeriodUnit.MONTH, 1),
    zenChanged = zenOld,
)

private val baseImport = MappedImport(
    mainCurrency = AMD,
    accounts = listOf(cashAccount, usdAccount),
    debtAccountIds = emptySet(),
    categories = listOf(foodCategory, cafeCategory, salaryCategory),
    labels = listOf(tripLabel),
    payees = listOf(shopPayee, employerPayee),
    operations = listOf(expenseOperation, incomeOperation, transferOperation, debtOperation),
    deletedOperations = emptyList(),
    allocations = listOf(cafeOctoberAllocation, cafeNovemberAllocation),
    recurring = listOf(rentRecurring),
    firstOperationDate = operationDate,
    skips = emptyList(),
    warnings = emptyList(),
)
private val referenceOnlyImport = baseImport.copy(
    operations = emptyList(),
    allocations = emptyList(),
    recurring = emptyList(),
    payees = listOf(shopPayee),
)

private data class RowCounts(
    val accounts: Int,
    val categories: Int,
    val labels: Int,
    val payees: Int,
    val operations: Int,
    val recurring: Int,
    val allocations: Int,
)

class ImporterTest {
    private var now = importTime
    private val clock = object : Clock {
        override fun now(): Instant = now
    }
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = Dispatchers.Unconfined
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    private val application = koinApplication {
        modules(databaseModule(platform), module { single<Clock> { clock } })
    }
    private val koin: Koin = application.koin

    private var mapped: MappedImport = baseImport
    private var ratesLoader: HistoricalRatesLoader = UnavailableHistoricalRates
    private val mapper = object : ZenmoneyMapper {
        override fun recurringCandidates(diff: ZenmoneyDiff): List<RecurringCandidate> = emptyList()
        override fun map(diff: ZenmoneyDiff, selectedReminderIds: Set<String>, today: LocalDate) = mapped
    }

    private val accounts get() = koin.get<AccountRepository>()
    private val categories get() = koin.get<CategoryRepository>()
    private val tags get() = koin.get<TagRepository>()
    private val payees get() = koin.get<PayeeRepository>()
    private val operations get() = koin.get<OperationRepository>()
    private val recurring get() = koin.get<RecurringOperationRepository>()
    private val budget get() = koin.get<BudgetRepository>()
    private val settings get() = koin.get<SettingsRepository>()

    @AfterTest
    fun tearDown() {
        application.close()
    }

    private var operationsOverride: OperationRepository? = null
    private var budgetOverride: BudgetRepository? = null

    private suspend fun runImport(onProgress: (ImportProgress) -> Unit = {}): ImportReport =
        DefaultZenmoneyImporter(
            mapper, accounts, categories, tags, payees, recurring, operationsOverride ?: operations,
            budgetOverride ?: budget, settings,
            ratesLoader, clock, TimeZone.UTC,
        ).import(ZenmoneyDiff(), emptySet(), onProgress)

    private fun zenRef(id: String) = ExternalRef(ExternalSource.ZENMONEY, id)

    private suspend fun rowCounts() = RowCounts(
        accounts.observeAccounts().first().size,
        categories.observeCategories().first().size,
        tags.observeTags().first().size,
        payees.observePayees().first().size,
        operations.observeOperations().first().size,
        recurring.observeRecurringOperations().first().size,
        budget.observeAllocations(YearMonth(2026, 1), YearMonth(2026, 12)).first().size,
    )

    private suspend fun expenseAmount(zenId: String): Long? =
        (operations.findByExternalRef(zenRef(zenId))?.details as? OperationDetails.Expense)?.amountMinor

    @Test
    fun `WHEN first import EXPECT every entity created and counted`() = runTest {
        // Prepare
        val expected = mapOf(
            EntityKind.ACCOUNT to 2,
            EntityKind.CATEGORY to 3,
            EntityKind.LABEL to 1,
            EntityKind.PAYEE to 2,
            EntityKind.OPERATION to 4,
            EntityKind.ALLOCATION to 2,
            EntityKind.RECURRING to 1,
        )

        // Do
        val actual = runImport().entities.mapValues { it.value.created }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit off-budget card and loan imported EXPECT only loan not counted in savings`() = runTest {
        // Prepare
        mapped = baseImport.copy(
            accounts = listOf(depositAccount, offBudgetCardAccount, loanAccount),
            operations = emptyList(),
            recurring = emptyList(),
            allocations = emptyList(),
        )
        val expected = mapOf("acc-deposit" to true, "acc-card" to true, "acc-loan" to false)

        // Do
        runImport()
        val actual = listOf("acc-deposit", "acc-card", "acc-loan").associateWith {
            accounts.findByExternalRef(zenRef(it))?.countInSavings
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN first import EXPECT balances match and no mismatches reported`() = runTest {
        // Prepare
        val expected = emptyList<Any>()

        // Do
        val actual = runImport().balanceMismatches

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN same data imported twice EXPECT nothing created the second time`() = runTest {
        // Prepare
        runImport()
        val expected = EntityKind.entries.associateWith { 0 }

        // Do
        val actual = runImport().entities.mapValues { it.value.created }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN same data imported twice EXPECT row counts unchanged`() = runTest {
        // Prepare
        runImport()
        val expected = rowCounts()

        // Do
        runImport()
        val actual = rowCounts()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation changed in Zenmoney later than our copy EXPECT it updated`() = runTest {
        // Prepare
        runImport()
        now = importTime + 1.hours
        val changed = expenseOperation.copy(
            details = MappedDetails.Expense("acc-cash", 17_000, "cat-cafe", PayeeRef.Merchant("m-shop")),
            zenChanged = importTime + 30.minutes,
        )
        mapped = baseImport.copy(operations = listOf(changed))
        val expected = 17_000L

        // Do
        runImport()
        val actual = expenseAmount("op-expense")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN given debt with envelope changed in Zenmoney later EXPECT amount updated and envelope kept`() = runTest {
        // Prepare
        runImport()
        now = importTime + 1.hours
        val food = assertNotNull(categories.findByExternalRef(zenRef("cat-food"))).id
        val ours = assertNotNull(operations.findByExternalRef(zenRef("op-debt")))
        val debt = ours.details as OperationDetails.Debt
        operations.update(ours.id, OperationInput(ours.date, debt.copy(categoryId = food), ours.comment, ours.tagIds))
        now = importTime + 2.hours
        mapped = baseImport.copy(
            operations = listOf(
                debtOperation.copy(
                    details = MappedDetails.Debt("acc-cash", 6_000, DebtDirection.GIVEN, PayeeRef.Merchant("m-shop")),
                    zenChanged = importTime + 90.minutes,
                ),
            ),
        )
        val expected = 6_000L to food

        // Do
        runImport()
        val updated = assertNotNull(operations.findByExternalRef(zenRef("op-debt"))).details as OperationDetails.Debt
        val actual = updated.amountMinor to updated.categoryId

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation edited here after Zenmoney change EXPECT our edit kept`() = runTest {
        // Prepare
        runImport()
        now = importTime + 1.hours
        val ours = assertNotNull(operations.findByExternalRef(zenRef("op-expense")))
        operations.update(
            ours.id,
            OperationInput(ours.date, (ours.details as OperationDetails.Expense).copy(amountMinor = 1_000), ours.comment, ours.tagIds),
        )
        now = importTime + 2.hours
        mapped = baseImport.copy(
            operations = listOf(
                expenseOperation.copy(
                    details = MappedDetails.Expense("acc-cash", 17_000, "cat-cafe", PayeeRef.Merchant("m-shop")),
                    zenChanged = importTime + 30.minutes,
                ),
            ),
        )
        val expected = 1_000L

        // Do
        runImport()
        val actual = expenseAmount("op-expense")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation edited here after Zenmoney change EXPECT local edit newer reported`() = runTest {
        // Prepare
        runImport()
        now = importTime + 1.hours
        val ours = assertNotNull(operations.findByExternalRef(zenRef("op-expense")))
        operations.update(
            ours.id,
            OperationInput(ours.date, (ours.details as OperationDetails.Expense).copy(amountMinor = 1_000), ours.comment, ours.tagIds),
        )
        now = importTime + 2.hours
        mapped = baseImport.copy(
            operations = listOf(
                expenseOperation.copy(
                    details = MappedDetails.Expense("acc-cash", 17_000, "cat-cafe", PayeeRef.Merchant("m-shop")),
                    zenChanged = importTime + 30.minutes,
                ),
            ),
        )
        val expected = mapOf(SkipReason.LOCAL_EDIT_NEWER to 1)

        // Do
        val actual = runImport().entities.getValue(EntityKind.OPERATION).skipped

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation has amount in another currency EXPECT original stored with import source`() = runTest {
        // Prepare
        mapped = baseImport.copy(operations = listOf(expenseInDollars))
        val expected = Money(4_200, USD) to ConversionSource.IMPORT

        // Do
        runImport()
        val details = assertNotNull(operations.findByExternalRef(zenRef("op-expense"))).details as OperationDetails.Expense
        val actual = details.original to details.conversionSource

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation imported before original amounts reimported EXPECT original filled despite older change`() = runTest {
        // Prepare
        runImport()
        now = importTime + 1.hours
        mapped = baseImport.copy(operations = listOf(expenseInDollars))
        val expected = Money(4_200, USD) to mapOf(EntityKind.OPERATION to 1)

        // Do
        val report = runImport()
        val details = assertNotNull(operations.findByExternalRef(zenRef("op-expense"))).details as OperationDetails.Expense
        val actual = details.original to report.entities.filterValues { it.updated > 0 }.mapValues { it.value.updated }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation edited here and original amount comes EXPECT our edit kept without original`() = runTest {
        // Prepare
        runImport()
        now = importTime + 1.hours
        val ours = assertNotNull(operations.findByExternalRef(zenRef("op-expense")))
        operations.update(
            ours.id,
            OperationInput(ours.date, (ours.details as OperationDetails.Expense).copy(amountMinor = 1_000), ours.comment, ours.tagIds),
        )
        now = importTime + 2.hours
        mapped = baseImport.copy(operations = listOf(expenseInDollars))
        val expected = (ours.details as OperationDetails.Expense).copy(amountMinor = 1_000)

        // Do
        runImport()
        val actual = assertNotNull(operations.findByExternalRef(zenRef("op-expense"))).details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation deleted here EXPECT it not brought back by next import`() = runTest {
        // Prepare
        runImport()
        operations.delete(assertNotNull(operations.findByExternalRef(zenRef("op-expense"))).id)
        now = importTime + 1.hours

        // Do
        runImport()
        val actual = operations.findByExternalRef(zenRef("op-expense"))?.meta?.deletedAt

        // Check
        assertNotNull(actual)
    }

    @Test
    fun `WHEN operation deleted here EXPECT deletion counted in report`() = runTest {
        // Prepare
        runImport()
        operations.delete(assertNotNull(operations.findByExternalRef(zenRef("op-expense"))).id)
        now = importTime + 1.hours
        val expected = 1

        // Do
        val actual = runImport().entities.getValue(EntityKind.OPERATION).deletedHere

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account deleted here EXPECT it not brought back by next import`() = runTest {
        // Prepare
        mapped = referenceOnlyImport
        runImport()
        accounts.delete(assertNotNull(accounts.findByExternalRef(zenRef("acc-usd"))).id)
        now = importTime + 1.hours
        mapped = baseImport

        // Do
        runImport()
        val actual = accounts.findByExternalRef(zenRef("acc-usd"))?.meta?.deletedAt

        // Check
        assertNotNull(actual)
    }

    @Test
    fun `WHEN account deleted here EXPECT only its operations skipped and the rest written`() = runTest {
        // Prepare
        mapped = referenceOnlyImport
        runImport()
        accounts.delete(assertNotNull(accounts.findByExternalRef(zenRef("acc-usd"))).id)
        now = importTime + 1.hours
        mapped = baseImport
        val expected = 3

        // Do
        runImport()
        val actual = operations.observeOperations().first().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account deleted here EXPECT transfer skipped with account deleted reason`() = runTest {
        // Prepare
        mapped = referenceOnlyImport
        runImport()
        accounts.delete(assertNotNull(accounts.findByExternalRef(zenRef("acc-usd"))).id)
        now = importTime + 1.hours
        mapped = baseImport
        val expected = mapOf(SkipReason.ACCOUNT_DELETED_LOCALLY to 1)

        // Do
        val actual = runImport().entities.getValue(EntityKind.OPERATION).skipped

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category deleted here EXPECT it not brought back and operation written without category`() = runTest {
        // Prepare
        mapped = referenceOnlyImport
        runImport()
        categories.delete(assertNotNull(categories.findByExternalRef(zenRef("cat-cafe"))).id)
        now = importTime + 1.hours
        mapped = baseImport.copy(operations = listOf(expenseOperation), allocations = emptyList(), recurring = emptyList())

        // Do
        runImport()
        val operation = assertNotNull(operations.findByExternalRef(zenRef("op-expense")))
        val actual = (operation.details as OperationDetails.Expense).categoryId to
            categories.findByExternalRef(zenRef("cat-cafe"))?.meta?.deletedAt?.let { true }

        // Check
        assertEquals(null to true, actual)
    }

    @Test
    fun `WHEN merchant deleted here EXPECT debt skipped and expense written without payee`() = runTest {
        // Prepare
        mapped = referenceOnlyImport
        runImport()
        payees.delete(assertNotNull(payees.findByExternalRef(zenRef("m-shop"))).id)
        now = importTime + 1.hours
        mapped = baseImport.copy(
            operations = listOf(expenseOperation, debtOperation),
            allocations = emptyList(),
            recurring = emptyList(),
        )
        val expected = Triple(null, 1, 1)

        // Do
        val report = runImport()
        val payeeOfExpense = (assertNotNull(operations.findByExternalRef(zenRef("op-expense"))).details as OperationDetails.Expense).payeeId
        val actual = Triple(
            payeeOfExpense,
            report.entities.getValue(EntityKind.OPERATION).skipped[SkipReason.COUNTERPARTY_DELETED_LOCALLY],
            report.entities.getValue(EntityKind.PAYEE).deletedHere,
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation deleted in Zenmoney later than our copy EXPECT it soft deleted here`() = runTest {
        // Prepare
        runImport()
        now = importTime + 1.hours
        mapped = baseImport.copy(
            operations = emptyList(),
            deletedOperations = listOf(MappedDeletedOperation("op-expense", importTime + 30.minutes)),
        )

        // Do
        runImport()
        val actual = operations.findByExternalRef(zenRef("op-expense"))?.meta?.deletedAt

        // Check
        assertNotNull(actual)
    }

    @Test
    fun `WHEN allocation entered by user without import key EXPECT it not overwritten`() = runTest {
        // Prepare
        mapped = referenceOnlyImport
        runImport()
        val cafe = assertNotNull(categories.findByExternalRef(zenRef("cat-cafe"))).id
        budget.setAllocations(listOf(AllocationChange(cafe, november, Money(7, AMD))))
        now = importTime + 1.hours
        mapped = baseImport.copy(operations = emptyList(), recurring = emptyList())
        val expected = Money(7, AMD)

        // Do
        runImport()
        val actual = budget.observeAllocations(november, november).first().single().amount

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN allocation entered by user without import key EXPECT conflict reported`() = runTest {
        // Prepare
        mapped = referenceOnlyImport
        runImport()
        val cafe = assertNotNull(categories.findByExternalRef(zenRef("cat-cafe"))).id
        budget.setAllocations(listOf(AllocationChange(cafe, november, Money(7, AMD))))
        now = importTime + 1.hours
        mapped = baseImport.copy(operations = emptyList(), recurring = emptyList())
        val expected = mapOf(SkipReason.BUDGET_USER_VALUE_KEPT to 1)

        // Do
        val actual = runImport().entities.getValue(EntityKind.ALLOCATION).skipped

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN settings empty EXPECT main currency and current month set`() = runTest {
        // Prepare
        val expected = BudgetSettings(AMD, november)

        // Do
        runImport()
        val actual = settings.observeBudgetSettings().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN import succeeds EXPECT last import time saved`() = runTest {
        // Prepare
        val expected = importTime

        // Do
        runImport()
        val actual = settings.observeLastImportAt().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN import repeated later EXPECT last import time updated`() = runTest {
        // Prepare
        val later = Instant.parse("2026-12-02T08:30:00Z")
        runImport()
        now = later
        val expected = later

        // Do
        runImport()
        val actual = settings.observeLastImportAt().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN import fails EXPECT last import time not saved`() = runTest {
        // Prepare
        operationsOverride = object : OperationRepository by operations {
            override suspend fun createAll(items: List<NewOperation>): List<OperationId> =
                throw IllegalStateException("disk full")
        }
        val expected: Instant? = null

        // Do
        runCatching { runImport() }
        val actual = settings.observeLastImportAt().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN settings already filled EXPECT them kept`() = runTest {
        // Prepare
        settings.setMainCurrency(USD)
        settings.setBudgetStartMonth(YearMonth(2026, 1))
        val expected = BudgetSettings(USD, YearMonth(2026, 1))

        // Do
        runImport()
        val actual = settings.observeBudgetSettings().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN start month is current EXPECT only earlier allocations counted as reference`() = runTest {
        // Prepare
        val expected = 1

        // Do
        val actual = runImport().referenceAllocations

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Zenmoney balance differs from computed EXPECT mismatch reported`() = runTest {
        // Prepare
        mapped = baseImport.copy(accounts = listOf(cashAccount.copy(expectedBalance = Money(1, AMD)), usdAccount))
        val expected = listOf(Money(1, AMD) to Money(240_000, AMD))

        // Do
        val actual = runImport().balanceMismatches.map { it.expected to it.actual }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rates loader unavailable EXPECT import succeeds with unavailable result`() = runTest {
        // Prepare
        val expected = RatesLoadResult.Unavailable

        // Do
        val actual = runImport().ratesResult

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rates loader fails EXPECT import succeeds with unavailable result`() = runTest {
        // Prepare
        ratesLoader = HistoricalRatesLoader { _, _, _, _ -> error("synthetic failure") }
        val expected = RatesLoadResult.Unavailable

        // Do
        val actual = runImport().ratesResult

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN all accounts in main currency EXPECT rates not requested`() = runTest {
        // Prepare
        mapped = baseImport.copy(accounts = listOf(cashAccount), operations = listOf(expenseOperation))
        val expected = null

        // Do
        val actual = runImport().ratesResult

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more than one batch of operations EXPECT progress after each batch`() = runTest {
        // Prepare
        mapped = baseImport.copy(
            operations = List(1_200) { expenseOperation.copy(zenId = "bulk-$it", recurringZenId = null) },
            allocations = emptyList(),
        )
        val progress = mutableListOf<ImportProgress>()
        val expected = listOf(500, 1_000, 1_200)

        // Do
        runImport { progress += it }
        val actual = progress.filter { it.stage == ImportStage.OPERATIONS }.map { it.done }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more than one batch of operations EXPECT all of them created`() = runTest {
        // Prepare
        mapped = baseImport.copy(
            operations = List(1_200) { expenseOperation.copy(zenId = "bulk-$it", recurringZenId = null) },
            allocations = emptyList(),
        )
        val expected = 1_200

        // Do
        val actual = runImport().entities.getValue(EntityKind.OPERATION).created

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN recurring rule imported EXPECT its Zenmoney id listed as imported`() = runTest {
        // Prepare
        runImport()
        val expected = setOf("rem-rent")

        // Do
        val actual = DefaultZenmoneyImporter(
            mapper, accounts, categories, tags, payees, recurring, operations, budget, settings,
            ratesLoader, clock, TimeZone.UTC,
        ).importedReminderIds()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation created EXPECT recurring link and original payee kept`() = runTest {
        // Prepare
        val expected = true to "SHOP 123"

        // Do
        runImport()
        val operation = assertNotNull(operations.findByExternalRef(zenRef("op-expense")))
        val actual = (operation.recurringOperationId != null) to operation.originalPayee

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee seen only by name EXPECT existing live payee reused`() = runTest {
        // Prepare
        payees.create("employer")
        val expected = 2

        // Do
        runImport()
        val actual = payees.observePayees().first().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN debt counterparty name matches merchant name EXPECT one payee for both`() = runTest {
        // Prepare
        val debtByName = debtOperation.copy(
            zenId = "op-debt-by-name",
            details = MappedDetails.Debt("acc-cash", 5_000, DebtDirection.GIVEN, PayeeRef.Name("shop")),
        )
        mapped = baseImport.copy(operations = listOf(debtOperation, debtByName), allocations = emptyList())
        val expected = 1

        // Do
        runImport()
        val actual = payees.observePayees().first().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN debt counterparty names differ only by letter case EXPECT one person`() = runTest {
        // Prepare
        val debtToAnna = debtOperation.copy(
            zenId = "op-debt-anna",
            details = MappedDetails.Debt("acc-cash", 5_000, DebtDirection.GIVEN, PayeeRef.Name("Anna")),
        )
        val debtFromAnna = debtOperation.copy(
            zenId = "op-debt-anna-lower",
            details = MappedDetails.Debt("acc-cash", 3_000, DebtDirection.RECEIVED, PayeeRef.Name("anna")),
        )
        mapped = baseImport.copy(operations = listOf(debtToAnna, debtFromAnna), allocations = emptyList())
        val expected = listOf("Anna")

        // Do
        runImport()
        val actual = payees.observePayees().first().map { it.name }.filter { it.equals("anna", ignoreCase = true) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee known only by name created EXPECT synthetic import key attached`() = runTest {
        // Prepare
        runImport()
        val expected = zenRef("name:Employer")

        // Do
        val id = assertNotNull(payees.findByName("Employer"))
        val actual = payees.observePayees().first().single { it.id == id }.externalRef

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation created EXPECT Zenmoney creation time kept`() = runTest {
        // Prepare
        val expected = zenOld

        // Do
        runImport()
        val actual = operations.findByExternalRef(zenRef("op-expense"))?.meta?.createdAt

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN named payee and its operation deleted here EXPECT payee not recreated`() = runTest {
        // Prepare
        runImport()
        operations.delete(assertNotNull(operations.findByExternalRef(zenRef("op-income"))).id)
        payees.delete(assertNotNull(payees.findByName("Employer")))
        now = importTime + 1.hours
        mapped = baseImport.copy(
            operations = listOf(incomeOperation, incomeOperation.copy(zenId = "op-income-2")),
            allocations = emptyList(),
        )

        // Do
        runImport()
        val actual = payees.findByName("Employer")

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN named payee deleted here EXPECT operation using it written without payee`() = runTest {
        // Prepare
        runImport()
        operations.delete(assertNotNull(operations.findByExternalRef(zenRef("op-income"))).id)
        payees.delete(assertNotNull(payees.findByName("Employer")))
        now = importTime + 1.hours
        mapped = baseImport.copy(
            operations = listOf(incomeOperation.copy(zenId = "op-income-2")),
            allocations = emptyList(),
        )

        // Do
        runImport()
        val operation = assertNotNull(operations.findByExternalRef(zenRef("op-income-2")))
        val actual = (operation.details as OperationDetails.Income).payeeId

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN named payee renamed here EXPECT no duplicate payee`() = runTest {
        // Prepare
        runImport()
        payees.rename(assertNotNull(payees.findByName("Employer")), "Boss")
        now = importTime + 1.hours
        val expected = rowCounts()

        // Do
        runImport()
        val actual = rowCounts()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN named payee renamed here EXPECT its operation not reported as locally edited`() = runTest {
        // Prepare
        runImport()
        payees.rename(assertNotNull(payees.findByName("Employer")), "Boss")
        now = importTime + 1.hours
        val expected = emptyMap<SkipReason, Int>()

        // Do
        val actual = runImport().entities.getValue(EntityKind.OPERATION).skipped

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN existing account has computed start date drifted EXPECT nothing reported`() = runTest {
        // Prepare
        runImport()
        now = importTime + 1.hours
        mapped = baseImport.copy(
            accounts = listOf(cashAccount.copy(input = cashInput.copy(startDate = LocalDate(2026, 11, 30))), usdAccount),
        )
        val expected = emptyMap<SkipReason, Int>()

        // Do
        val actual = runImport().entities.getValue(EntityKind.ACCOUNT).skipped

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN existing account differs in Zenmoney EXPECT it kept and reported`() = runTest {
        // Prepare
        runImport()
        now = importTime + 1.hours
        mapped = baseImport.copy(
            accounts = listOf(
                cashAccount.copy(input = cashInput.copy(name = "Wallet"), zenChanged = importTime + 30.minutes),
                usdAccount,
            ),
        )
        val expected = mapOf(SkipReason.ACCOUNT_KEPT_LOCAL to 1)

        // Do
        val actual = runImport().entities.getValue(EntityKind.ACCOUNT).skipped

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN existing account differs in Zenmoney EXPECT our account unchanged`() = runTest {
        // Prepare
        runImport()
        now = importTime + 1.hours
        mapped = baseImport.copy(
            accounts = listOf(
                cashAccount.copy(input = cashInput.copy(name = "Wallet"), zenChanged = importTime + 30.minutes),
                usdAccount,
            ),
        )
        val expected = "Cash"

        // Do
        runImport()
        val actual = accounts.findByExternalRef(zenRef("acc-cash"))?.name

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN our main currency differs from allocation currency EXPECT allocations skipped`() = runTest {
        // Prepare
        settings.setMainCurrency(USD)
        val expected = mapOf(SkipReason.BUDGET_CURRENCY_DIFFERS to 2)

        // Do
        val actual = runImport().entities.getValue(EntityKind.ALLOCATION).skipped

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN storage rejects one category EXPECT it skipped and import goes on`() = runTest {
        // Prepare
        val leaf = MappedCategory("cat-leaf", "cat-cafe", "Leaf", CategoryKind.EXPENSE, false, null, null, zenOld)
        mapped = baseImport.copy(categories = baseImport.categories + leaf)
        val expected = mapOf(SkipReason.RECORD_REJECTED to 1) to 4

        // Do
        val report = runImport()
        val actual = report.entities.getValue(EntityKind.CATEGORY).skipped to
            report.entities.getValue(EntityKind.OPERATION).created

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN label deleted here EXPECT operation written without it`() = runTest {
        // Prepare
        mapped = referenceOnlyImport
        runImport()
        tags.delete(assertNotNull(tags.findByExternalRef(zenRef("lbl-trip"))).id)
        now = importTime + 1.hours
        mapped = baseImport
        val expected = emptySet<Any>()

        // Do
        runImport()
        val actual = assertNotNull(operations.findByExternalRef(zenRef("op-expense"))).tagIds

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN label deleted here EXPECT it not brought back`() = runTest {
        // Prepare
        mapped = referenceOnlyImport
        runImport()
        tags.delete(assertNotNull(tags.findByExternalRef(zenRef("lbl-trip"))).id)
        now = importTime + 1.hours
        mapped = baseImport

        // Do
        runImport()
        val actual = tags.findByExternalRef(zenRef("lbl-trip"))?.meta?.deletedAt

        // Check
        assertNotNull(actual)
    }

    @Test
    fun `WHEN recurring rule deleted here EXPECT new operation written without link`() = runTest {
        // Prepare
        mapped = referenceOnlyImport.copy(recurring = listOf(rentRecurring))
        runImport()
        recurring.delete(assertNotNull(recurring.findByExternalRef(zenRef("rem-rent"))).id)
        now = importTime + 1.hours
        mapped = baseImport

        // Do
        runImport()
        val actual = assertNotNull(operations.findByExternalRef(zenRef("op-expense"))).recurringOperationId

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN recurring rule deleted here EXPECT it not brought back`() = runTest {
        // Prepare
        mapped = referenceOnlyImport.copy(recurring = listOf(rentRecurring))
        runImport()
        recurring.delete(assertNotNull(recurring.findByExternalRef(zenRef("rem-rent"))).id)
        now = importTime + 1.hours
        mapped = baseImport

        // Do
        runImport()
        val actual = recurring.findByExternalRef(zenRef("rem-rent"))?.meta?.deletedAt

        // Check
        assertNotNull(actual)
    }

    @Test
    fun `WHEN allocation unchanged in Zenmoney EXPECT it counted unchanged`() = runTest {
        // Prepare
        runImport()
        now = importTime + 1.hours
        val expected = 2

        // Do
        val actual = runImport().entities.getValue(EntityKind.ALLOCATION).unchanged

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN allocation changed in Zenmoney later EXPECT it updated`() = runTest {
        // Prepare
        runImport()
        now = importTime + 1.hours
        mapped = baseImport.copy(
            operations = emptyList(),
            allocations = listOf(
                cafeNovemberAllocation.copy(amount = Money(60_000, AMD), zenChanged = importTime + 30.minutes),
            ),
        )
        val expected = Money(60_000, AMD)

        // Do
        runImport()
        val actual = budget.observeAllocations(november, november).first().single().amount

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN allocation edited here after Zenmoney change EXPECT local edit newer reported`() = runTest {
        // Prepare
        runImport()
        now = importTime + 1.hours
        val cafe = assertNotNull(categories.findByExternalRef(zenRef("cat-cafe"))).id
        budget.setAllocations(
            listOf(AllocationChange(cafe, november, Money(7, AMD), zenRef(cafeNovemberAllocation.externalId))),
        )
        now = importTime + 2.hours
        mapped = baseImport.copy(
            operations = emptyList(),
            allocations = listOf(
                cafeNovemberAllocation.copy(amount = Money(60_000, AMD), zenChanged = importTime + 30.minutes),
            ),
        )
        val expected = mapOf(SkipReason.LOCAL_EDIT_NEWER to 1)

        // Do
        val actual = runImport().entities.getValue(EntityKind.ALLOCATION).skipped

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN allocation deleted here EXPECT it counted and not brought back`() = runTest {
        // Prepare
        runImport()
        koin.get<SqlDriver>().execute(
            null,
            "UPDATE budget_allocation SET deleted_at = 1 WHERE external_id = '${cafeNovemberAllocation.externalId}'",
            0,
        )
        now = importTime + 1.hours
        val expected = 1 to 1

        // Do
        val report = runImport().entities.getValue(EntityKind.ALLOCATION)
        val actual = report.deletedHere to budget.observeAllocations(november, november).first().size.let { 1 - it }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category changed in Zenmoney later EXPECT it updated`() = runTest {
        // Prepare
        runImport()
        now = importTime + 1.hours
        mapped = baseImport.copy(categories = listOf(foodCategory.copy(name = "Meals", zenChanged = importTime + 30.minutes)))
        val expected = "Meals"

        // Do
        runImport()
        val actual = categories.findByExternalRef(zenRef("cat-food"))?.name

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category edited here after Zenmoney change EXPECT local edit newer reported`() = runTest {
        // Prepare
        runImport()
        now = importTime + 1.hours
        val ours = assertNotNull(categories.findByExternalRef(zenRef("cat-food")))
        categories.update(ours.id, CategoryInput(null, "Mine", CategoryKind.EXPENSE, false, null, null))
        now = importTime + 2.hours
        mapped = baseImport.copy(categories = listOf(foodCategory.copy(name = "Meals", zenChanged = importTime + 30.minutes)))
        val expected = mapOf(SkipReason.LOCAL_EDIT_NEWER to 1)

        // Do
        val actual = runImport().entities.getValue(EntityKind.CATEGORY).skipped

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN label changed in Zenmoney later EXPECT it updated`() = runTest {
        // Prepare
        runImport()
        now = importTime + 1.hours
        mapped = baseImport.copy(labels = listOf(tripLabel.copy(name = "Journey", zenChanged = importTime + 30.minutes)))
        val expected = "Journey"

        // Do
        runImport()
        val actual = tags.findByExternalRef(zenRef("lbl-trip"))?.name

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN label edited here after Zenmoney change EXPECT local edit newer reported`() = runTest {
        // Prepare
        runImport()
        now = importTime + 1.hours
        val ours = assertNotNull(tags.findByExternalRef(zenRef("lbl-trip")))
        tags.update(ours.id, TagInput("Mine", false))
        now = importTime + 2.hours
        mapped = baseImport.copy(labels = listOf(tripLabel.copy(name = "Journey", zenChanged = importTime + 30.minutes)))
        val expected = mapOf(SkipReason.LOCAL_EDIT_NEWER to 1)

        // Do
        val actual = runImport().entities.getValue(EntityKind.LABEL).skipped

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN merchant renamed in Zenmoney later EXPECT payee renamed`() = runTest {
        // Prepare
        runImport()
        now = importTime + 1.hours
        mapped = baseImport.copy(payees = listOf(shopPayee.copy(name = "Market", zenChanged = importTime + 30.minutes)))
        val expected = "Market"

        // Do
        runImport()
        val actual = payees.findByExternalRef(zenRef("m-shop"))?.name

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN merchant merged into another payee EXPECT next import adds and revives nobody`() = runTest {
        // Prepare
        runImport()
        val shop = payees.findByExternalRef(zenRef("m-shop"))!!.id
        val holder = payees.create("Holder")
        now = importTime + 1.hours
        payees.merge(shop, holder)
        val expected = Triple(listOf("Employer", "Holder"), holder, holder)

        // Do
        runImport()
        val details = operations.findByExternalRef(zenRef("op-expense"))!!.details as OperationDetails.Expense
        val actual = Triple(
            payees.observePayees().first().map { it.name }.sorted(),
            payees.findByExternalRef(zenRef("m-shop"))?.id,
            details.payeeId,
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN merchant deleted by another device still has operations EXPECT next import updates them and keeps the payee`() = runTest {
        // Prepare
        runImport()
        val shop = assertNotNull(payees.findByExternalRef(zenRef("m-shop"))).id
        koin.get<MonetaDatabase>().payeeQueries.softDelete(now.toEpochMilliseconds(), now.toEpochMilliseconds(), shop.value.toString())
        now = importTime + 1.hours
        mapped = baseImport.copy(operations = listOf(expenseOperation.copy(comment = "dinner", zenChanged = importTime + 30.minutes)))
        val expected = Triple("dinner", shop, null)

        // Do
        val report = runImport()
        val operation = assertNotNull(operations.findByExternalRef(zenRef("op-expense")))
        val actual = Triple(operation.comment, (operation.details as OperationDetails.Expense).payeeId, report.entities[EntityKind.PAYEE]?.deletedHere?.takeIf { it > 0 })

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN merchant renamed here after Zenmoney change EXPECT local edit newer reported`() = runTest {
        // Prepare
        runImport()
        now = importTime + 1.hours
        payees.rename(assertNotNull(payees.findByExternalRef(zenRef("m-shop"))).id, "Mine")
        now = importTime + 2.hours
        mapped = baseImport.copy(payees = listOf(shopPayee.copy(name = "Market", zenChanged = importTime + 30.minutes)))
        val expected = mapOf(SkipReason.LOCAL_EDIT_NEWER to 1)

        // Do
        val actual = runImport().entities.getValue(EntityKind.PAYEE).skipped

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN recurring rule changed in Zenmoney later EXPECT it updated`() = runTest {
        // Prepare
        runImport()
        now = importTime + 1.hours
        mapped = baseImport.copy(recurring = listOf(rentRecurring.copy(comment = "rent 2", zenChanged = importTime + 30.minutes)))
        val expected = "rent 2"

        // Do
        runImport()
        val actual = recurring.findByExternalRef(zenRef("rem-rent"))?.comment

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN recurring rule imported again unchanged EXPECT it reported unchanged`() = runTest {
        // Prepare
        mapped = baseImport.copy(recurring = listOf(rentRecurring.copy(trackFrom = LocalDate(2026, 12, 2))))
        runImport()
        now = importTime + 1.hours
        val expected = 1

        // Do
        val actual = runImport().entities.getValue(EntityKind.RECURRING).unchanged

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN markers move back on repeated import EXPECT track from not decreased`() = runTest {
        // Prepare
        mapped = baseImport.copy(recurring = listOf(rentRecurring.copy(trackFrom = LocalDate(2026, 12, 2))))
        runImport()
        now = importTime + 1.hours
        mapped = baseImport.copy(recurring = listOf(rentRecurring.copy(trackFrom = LocalDate(2026, 11, 2))))
        val expected = LocalDate(2026, 12, 2)

        // Do
        runImport()
        val actual = recurring.findByExternalRef(zenRef("rem-rent"))?.trackFrom

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN new processed marker moves track from EXPECT overdue occurrence no longer expected`() = runTest {
        // Prepare
        mapped = baseImport.copy(recurring = listOf(rentRecurring.copy(trackFrom = LocalDate(2026, 12, 2))))
        runImport()
        now = importTime + 1.hours
        mapped = baseImport.copy(recurring = listOf(rentRecurring.copy(trackFrom = LocalDate(2027, 1, 2))))
        val expected = emptyList<LocalDate>()

        // Do
        runImport()
        val rule = assertNotNull(recurring.findByExternalRef(zenRef("rem-rent")))
        val actual = RecurringPlan.expected(listOf(rule), emptySet(), LocalDate(2027, 1, 20)).map { it.date }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN recurring rule edited here after Zenmoney change EXPECT local edit newer reported`() = runTest {
        // Prepare
        runImport()
        now = importTime + 1.hours
        val ours = assertNotNull(recurring.findByExternalRef(zenRef("rem-rent")))
        recurring.update(ours.id, RecurringOperationInput(ours.details, "mine", ours.rule))
        now = importTime + 2.hours
        mapped = baseImport.copy(recurring = listOf(rentRecurring.copy(comment = "rent 2", zenChanged = importTime + 30.minutes)))
        val expected = mapOf(SkipReason.LOCAL_EDIT_NEWER to 1)

        // Do
        val actual = runImport().entities.getValue(EntityKind.RECURRING).skipped

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation deleted in Zenmoney and unknown here EXPECT zen deleted counted`() = runTest {
        // Prepare
        mapped = baseImport.copy(
            operations = emptyList(),
            deletedOperations = listOf(MappedDeletedOperation("op-unknown", zenOld)),
        )
        val expected = mapOf(SkipReason.ZEN_DELETED to 1)

        // Do
        val actual = runImport().entities.getValue(EntityKind.OPERATION).skipped

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation edited here after deletion in Zenmoney EXPECT it kept and reported`() = runTest {
        // Prepare
        runImport()
        now = importTime + 1.hours
        val ours = assertNotNull(operations.findByExternalRef(zenRef("op-expense")))
        operations.update(ours.id, OperationInput(ours.date, ours.details, "mine", ours.tagIds))
        now = importTime + 2.hours
        mapped = baseImport.copy(
            operations = emptyList(),
            deletedOperations = listOf(MappedDeletedOperation("op-expense", importTime + 30.minutes)),
        )
        val expected = mapOf(SkipReason.LOCAL_EDIT_NEWER to 1)

        // Do
        val actual = runImport().entities.getValue(EntityKind.OPERATION).skipped

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN storage rejects one operation of a batch EXPECT the others created and it skipped`() = runTest {
        // Prepare
        val real = operations
        operationsOverride = object : OperationRepository by real {
            override suspend fun createAll(items: List<NewOperation>): List<OperationId> {
                if (items.any { it.externalRef?.id == "op-income" }) throw DomainException.InvalidInput("synthetic")
                return real.createAll(items)
            }
        }
        val expected = 3 to mapOf(SkipReason.RECORD_REJECTED to 1)

        // Do
        val counters = runImport().entities.getValue(EntityKind.OPERATION)
        val actual = counters.created to counters.skipped

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN storage rejects update of an operation EXPECT it skipped and import goes on`() = runTest {
        // Prepare
        runImport()
        now = importTime + 1.hours
        val real = operations
        operationsOverride = object : OperationRepository by real {
            override suspend fun update(id: OperationId, input: OperationInput) {
                throw DomainException.InvalidInput("synthetic")
            }
        }
        mapped = baseImport.copy(
            operations = listOf(
                expenseOperation.copy(
                    details = MappedDetails.Expense("acc-cash", 17_000, "cat-cafe", PayeeRef.Merchant("m-shop")),
                    zenChanged = importTime + 30.minutes,
                ),
            ),
        )
        val expected = mapOf(SkipReason.RECORD_REJECTED to 1)

        // Do
        val actual = runImport().entities.getValue(EntityKind.OPERATION).skipped

        // Check
        assertEquals(expected, actual)
    }

    private fun rejectingOctober(real: BudgetRepository) = object : BudgetRepository by real {
        override suspend fun setAllocations(changes: List<AllocationChange>) {
            if (changes.any { it.externalRef?.id == cafeOctoberAllocation.externalId }) {
                throw DomainException.InvalidInput("synthetic")
            }
            real.setAllocations(changes)
        }
    }

    @Test
    fun `WHEN storage rejects one allocation EXPECT only written ones counted as created`() = runTest {
        // Prepare
        budgetOverride = rejectingOctober(budget)
        val expected = 1 to mapOf(SkipReason.RECORD_REJECTED to 1)

        // Do
        val counters = runImport().entities.getValue(EntityKind.ALLOCATION)
        val actual = counters.created to counters.skipped

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN storage rejects reference allocation EXPECT it not counted as reference`() = runTest {
        // Prepare
        budgetOverride = rejectingOctober(budget)
        val expected = 0

        // Do
        val actual = runImport().referenceAllocations

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN debt counterparty known by name deleted here EXPECT debt skipped with that reason`() = runTest {
        // Prepare
        val namedDebt = debtOperation.copy(
            zenId = "op-debt-named",
            details = MappedDetails.Debt("acc-cash", 5_000, DebtDirection.GIVEN, PayeeRef.Name("Neighbor")),
        )
        mapped = baseImport.copy(operations = listOf(namedDebt), allocations = emptyList())
        runImport()
        operations.delete(assertNotNull(operations.findByExternalRef(zenRef("op-debt-named"))).id)
        payees.delete(assertNotNull(payees.findByName("Neighbor")))
        now = importTime + 1.hours
        mapped = baseImport.copy(operations = listOf(namedDebt.copy(zenId = "op-debt-named-2")), allocations = emptyList())
        val expected = mapOf(SkipReason.COUNTERPARTY_DELETED_LOCALLY to 1)

        // Do
        val actual = runImport().entities.getValue(EntityKind.OPERATION).skipped

        // Check
        assertEquals(expected, actual)
    }

    private val shopTextOperation = incomeOperation.copy(
        zenId = "op-shop-text",
        details = MappedDetails.Income("acc-cash", 1_000, null, PayeeRef.Name("Shop")),
    )

    @Test
    fun `WHEN payee matched by name renamed here EXPECT no payee added by next import`() = runTest {
        // Prepare
        mapped = baseImport.copy(operations = listOf(shopTextOperation), allocations = emptyList())
        runImport()
        payees.rename(assertNotNull(payees.findByExternalRef(zenRef("m-shop"))).id, "Mine")
        now = importTime + 1.hours
        val expected = rowCounts()

        // Do
        runImport()
        val actual = rowCounts()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee matched by name renamed here EXPECT its operation not reported as locally edited`() = runTest {
        // Prepare
        mapped = baseImport.copy(operations = listOf(shopTextOperation), allocations = emptyList())
        runImport()
        payees.rename(assertNotNull(payees.findByExternalRef(zenRef("m-shop"))).id, "Mine")
        now = importTime + 1.hours
        val expected = emptyMap<SkipReason, Int>()

        // Do
        val actual = runImport().entities.getValue(EntityKind.OPERATION).skipped

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN existing account changes currency in Zenmoney EXPECT currency locked reported`() = runTest {
        // Prepare
        runImport()
        now = importTime + 1.hours
        mapped = baseImport.copy(accounts = listOf(cashAccount, usdAccount.copy(input = usdInput.copy(currency = AMD))))
        val expected = mapOf(SkipReason.ACCOUNT_CURRENCY_LOCKED to 1)

        // Do
        val actual = runImport().entities.getValue(EntityKind.ACCOUNT).skipped

        // Check
        assertEquals(expected, actual)
    }

    private suspend fun importWithNewTextPayeeOperationFirst() {
        mapped = baseImport.copy(operations = listOf(shopTextOperation), allocations = emptyList())
        runImport()
        payees.rename(assertNotNull(payees.findByExternalRef(zenRef("m-shop"))).id, "Mine")
        now = importTime + 1.hours
        mapped = baseImport.copy(
            operations = listOf(shopTextOperation.copy(zenId = "op-shop-text-new"), shopTextOperation),
            allocations = emptyList(),
        )
        runImport()
        now = importTime + 2.hours
    }

    @Test
    fun `WHEN new operation with same payee text appears before an existing one EXPECT existing not reported`() = runTest {
        // Prepare
        importWithNewTextPayeeOperationFirst()
        val expected = emptyMap<SkipReason, Int>()

        // Do
        val actual = runImport().entities.getValue(EntityKind.OPERATION).skipped

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN new operation with same payee text appears before an existing one EXPECT existing keeps its payee`() = runTest {
        // Prepare
        importWithNewTextPayeeOperationFirst()
        val before = (assertNotNull(operations.findByExternalRef(zenRef("op-shop-text"))).details as OperationDetails.Income).payeeId

        // Do
        runImport()
        val actual = (assertNotNull(operations.findByExternalRef(zenRef("op-shop-text"))).details as OperationDetails.Income).payeeId

        // Check
        assertEquals(before, actual)
    }

    @Test
    fun `WHEN account got its currency locked EXPECT its new operations skipped with that reason`() = runTest {
        // Prepare
        runImport()
        now = importTime + 1.hours
        mapped = baseImport.copy(
            accounts = listOf(cashAccount, usdAccount.copy(input = usdInput.copy(currency = AMD))),
            operations = listOf(transferOperation.copy(zenId = "op-transfer-2")),
            allocations = emptyList(),
        )
        val expected = mapOf(SkipReason.ACCOUNT_CURRENCY_LOCKED to 1)

        // Do
        val actual = runImport().entities.getValue(EntityKind.OPERATION).skipped

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN zero allocation and category deleted here EXPECT skipped as zero`() = runTest {
        // Prepare
        mapped = referenceOnlyImport
        runImport()
        categories.delete(assertNotNull(categories.findByExternalRef(zenRef("cat-cafe"))).id)
        now = importTime + 1.days
        mapped = referenceOnlyImport.copy(allocations = listOf(cafeNovemberZeroed))
        val expected = mapOf(SkipReason.BUDGET_ZERO to 1)

        // Do
        val actual = runImport().entities.getValue(EntityKind.ALLOCATION).skipped

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN zero allocation and our main currency differs EXPECT skipped as zero`() = runTest {
        // Prepare
        settings.setMainCurrency(USD)
        mapped = referenceOnlyImport.copy(allocations = listOf(cafeNovemberZeroed))
        val expected = mapOf(SkipReason.BUDGET_ZERO to 1)

        // Do
        val actual = runImport().entities.getValue(EntityKind.ALLOCATION).skipped

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN zero allocation and user value without import key EXPECT user value kept`() = runTest {
        // Prepare
        mapped = referenceOnlyImport
        runImport()
        val cafe = assertNotNull(categories.findByExternalRef(zenRef("cat-cafe"))).id
        budget.setAllocations(listOf(AllocationChange(cafe, november, Money(7, AMD))))
        now = importTime + 1.days
        mapped = referenceOnlyImport.copy(allocations = listOf(cafeNovemberZeroed))
        val expected = Money(7, AMD)

        // Do
        runImport()
        val actual = budget.observeAllocations(november, november).first().single().amount

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN zero allocation and user value without import key EXPECT skipped as zero`() = runTest {
        // Prepare
        mapped = referenceOnlyImport
        runImport()
        val cafe = assertNotNull(categories.findByExternalRef(zenRef("cat-cafe"))).id
        budget.setAllocations(listOf(AllocationChange(cafe, november, Money(7, AMD))))
        now = importTime + 1.days
        mapped = referenceOnlyImport.copy(allocations = listOf(cafeNovemberZeroed))
        val expected = mapOf(SkipReason.BUDGET_ZERO to 1)

        // Do
        val actual = runImport().entities.getValue(EntityKind.ALLOCATION).skipped

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reference allocation zeroed in Zenmoney EXPECT it not counted as reference`() = runTest {
        // Prepare
        mapped = referenceOnlyImport.copy(allocations = listOf(cafeOctoberAllocation))
        runImport()
        now = importTime + 1.days
        mapped = referenceOnlyImport.copy(allocations = listOf(cafeOctoberZeroed))
        val expected = 0

        // Do
        val actual = runImport().referenceAllocations

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN zero allocations mapped EXPECT them not counted in allocations progress`() = runTest {
        // Prepare
        mapped = referenceOnlyImport.copy(allocations = listOf(cafeOctoberAllocation, cafeNovemberZeroed))
        val progress = mutableListOf<ImportProgress>()
        val expected = listOf(1)

        // Do
        runImport { progress += it }
        val actual = progress.filter { it.stage == ImportStage.ALLOCATIONS }.map { it.done }

        // Check
        assertEquals(expected, actual)
    }
}
