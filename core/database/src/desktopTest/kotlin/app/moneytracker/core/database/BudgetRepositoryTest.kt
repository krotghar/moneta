package app.moneytracker.core.database

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.database.internal.RecordWriter
import app.moneytracker.core.database.repository.SqlAccountRepository
import app.moneytracker.core.database.repository.SqlBudgetRepository
import app.moneytracker.core.database.repository.SqlCategoryRepository
import app.moneytracker.core.database.repository.SqlOperationRepository
import app.moneytracker.core.database.repository.SqlPayeeRepository
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.account.AccountInput
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.budget.AllocationChange
import app.moneytracker.core.model.budget.BudgetAllocation
import app.moneytracker.core.model.budget.BudgetAllocationId
import app.moneytracker.core.model.budget.BudgetFlow
import app.moneytracker.core.model.budget.FlowDirection
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.category.CategoryInput
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.core.model.common.AuthorId
import app.moneytracker.core.model.common.ExternalRef
import app.moneytracker.core.model.common.ExternalSource
import app.moneytracker.core.model.common.RecordMeta
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.DebtDirection
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationInput
import app.moneytracker.core.model.operation.OperationKind
import app.moneytracker.core.model.payee.PayeeId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val NOW = Instant.fromEpochMilliseconds(1_700_000_000_000)
private val authorId = AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa"))
private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")

private val budgetAccountUuid1 = Uuid.parse("00000000-0000-0000-0000-000000000011")
private val budgetAccountUuid2 = Uuid.parse("00000000-0000-0000-0000-000000000012")
private val trackedUsdUuid = Uuid.parse("00000000-0000-0000-0000-000000000013")
private val trackedDepositUuid = Uuid.parse("00000000-0000-0000-0000-000000000014")
private val budgetUsdUuid = Uuid.parse("00000000-0000-0000-0000-000000000015")
private val foodUuid = Uuid.parse("00000000-0000-0000-0000-000000000031")
private val salaryUuid = Uuid.parse("00000000-0000-0000-0000-000000000032")
private val payeeUuid = Uuid.parse("00000000-0000-0000-0000-000000000041")
private val allocationUuid1 = Uuid.parse("00000000-0000-0000-0000-000000000081")
private val allocationUuid2 = Uuid.parse("00000000-0000-0000-0000-000000000082")
private val allocationUuid3 = Uuid.parse("00000000-0000-0000-0000-000000000083")

private val budget1 = AccountId(budgetAccountUuid1)
private val budget2 = AccountId(budgetAccountUuid2)
private val trackedUsd = AccountId(trackedUsdUuid)
private val trackedDeposit = AccountId(trackedDepositUuid)
private val budgetUsd = AccountId(budgetUsdUuid)
private val food = CategoryId(foodUuid)
private val salary = CategoryId(salaryUuid)
private val counterparty = PayeeId(payeeUuid)

private val october = YearMonth(2026, 10)
private val november = YearMonth(2026, 11)
private val december = YearMonth(2026, 12)

private val zmAllocation = ExternalRef(ExternalSource.ZENMONEY, "tag-1|2026-11-01")

class BudgetRepositoryTest {
    private val ids = ArrayDeque(
        listOf(
            budgetAccountUuid1, budgetAccountUuid2, trackedUsdUuid, trackedDepositUuid, budgetUsdUuid, foodUuid,
            salaryUuid, payeeUuid, allocationUuid1, allocationUuid2, allocationUuid3,
        ),
    )
    private val driver = JdbcSqliteDriver(
        JdbcSqliteDriver.IN_MEMORY,
        Properties().apply { put("foreign_keys", "true") },
        MoneyTrackerDatabase.Schema,
    )
    private val database = MoneyTrackerDatabase(driver)
    private val dispatcher = StandardTestDispatcher()
    private val clock = object : Clock {
        override fun now() = NOW
    }
    private val writer = RecordWriter(database, clock, { authorId }, dispatcher)
    private val idGenerator = { ids.removeFirst() }
    private val repository = SqlBudgetRepository(database, writer, idGenerator, dispatcher)

    @AfterTest
    fun tearDown() {
        driver.close()
    }

    private suspend fun createCategories() {
        val categories = SqlCategoryRepository(database, writer, idGenerator, dispatcher)
        categories.create(CategoryInput(null, "Food", CategoryKind.EXPENSE, false, null, null))
        categories.create(CategoryInput(null, "Salary", CategoryKind.INCOME, false, null, null))
    }

    @Test
    fun `WHEN allocation set EXPECT it is observed with meta`() = runTest(dispatcher) {
        // Prepare
        ids.clear()
        ids.addAll(listOf(foodUuid, salaryUuid, allocationUuid1))
        createCategories()
        val expected = listOf(
            BudgetAllocation(
                id = BudgetAllocationId(allocationUuid1),
                categoryId = food,
                month = november,
                amount = Money(50_000, AMD),
                externalRef = zmAllocation,
                meta = RecordMeta(NOW, NOW, null, authorId),
            ),
        )

        // Do
        repository.setAllocations(listOf(AllocationChange(food, november, Money(50_000, AMD), zmAllocation)))
        val actual = repository.observeAllocations(november, november).first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN allocation set twice for same category and month EXPECT same row updated`() = runTest(dispatcher) {
        // Prepare
        ids.clear()
        ids.addAll(listOf(foodUuid, salaryUuid, allocationUuid1, allocationUuid2))
        createCategories()
        val expected = listOf(
            BudgetAllocation(
                id = BudgetAllocationId(allocationUuid1),
                categoryId = food,
                month = november,
                amount = Money(70_000, AMD),
                externalRef = null,
                meta = RecordMeta(NOW, NOW, null, authorId),
            ),
        )

        // Do
        repository.setAllocations(listOf(AllocationChange(food, november, Money(50_000, AMD))))
        repository.setAllocations(listOf(AllocationChange(food, november, Money(70_000, AMD))))
        val actual = repository.observeAllocations(november, november).first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN negative allocation set EXPECT it is stored`() = runTest(dispatcher) {
        // Prepare
        ids.clear()
        ids.addAll(listOf(foodUuid, salaryUuid, allocationUuid1))
        createCategories()
        val expected = listOf(
            BudgetAllocation(
                id = BudgetAllocationId(allocationUuid1),
                categoryId = food,
                month = november,
                amount = Money(-12_000, AMD),
                externalRef = null,
                meta = RecordMeta(NOW, NOW, null, authorId),
            ),
        )

        // Do
        repository.setAllocations(listOf(AllocationChange(food, november, Money(-12_000, AMD))))
        val actual = repository.observeAllocations(november, november).first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN allocations observed for month range EXPECT only months inside it`() = runTest(dispatcher) {
        // Prepare
        ids.clear()
        ids.addAll(listOf(foodUuid, salaryUuid, allocationUuid1, allocationUuid2, allocationUuid3))
        createCategories()
        repository.setAllocations(
            listOf(
                AllocationChange(food, october, Money(1_000, AMD)),
                AllocationChange(food, november, Money(2_000, AMD)),
                AllocationChange(food, december, Money(3_000, AMD)),
            ),
        )
        val meta = RecordMeta(NOW, NOW, null, authorId)
        val expected = listOf(
            BudgetAllocation(BudgetAllocationId(allocationUuid2), food, november, Money(2_000, AMD), null, meta),
            BudgetAllocation(BudgetAllocationId(allocationUuid3), food, december, Money(3_000, AMD), null, meta),
        )

        // Do
        val actual = repository.observeAllocations(november, december).first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget flows observed EXPECT raw movements of budget accounts only`() = runTest(dispatcher) {
        // Prepare
        val accounts = SqlAccountRepository(database, writer, idGenerator, dispatcher)
        val start = LocalDate(2026, 1, 1)
        accounts.create(AccountInput("Budget 1", AccountType.CARD, AMD, true, false, 0, start, null))
        accounts.create(AccountInput("Budget 2", AccountType.CASH, AMD, true, false, 0, start, null))
        accounts.create(AccountInput("Tracked USD", AccountType.BANK_ACCOUNT, USD, false, false, 0, start, null))
        accounts.create(AccountInput("Tracked deposit", AccountType.DEPOSIT, AMD, false, false, 0, start, null))
        accounts.create(AccountInput("Budget USD", AccountType.CASH, USD, true, false, 0, start, null))
        createCategories()
        SqlPayeeRepository(database, writer, idGenerator, dispatcher).create("Friend")
        val operations = SqlOperationRepository(database, writer, { Uuid.random() }, dispatcher)
        val nov10 = LocalDate(2026, 11, 10)
        val dec5 = LocalDate(2026, 12, 5)
        operations.create(OperationInput(nov10, OperationDetails.Expense(budget1, 10_000, food, null), null, emptySet()))
        operations.create(OperationInput(nov10, OperationDetails.Expense(budget2, 5_000, food, null), null, emptySet()))
        operations.create(OperationInput(nov10, OperationDetails.Income(budget1, 500_000, salary, null), null, emptySet()))
        operations.create(
            OperationInput(nov10, OperationDetails.Transfer(budget1, 30_000, trackedDeposit, 30_000, null), null, emptySet()),
        )
        operations.create(
            OperationInput(nov10, OperationDetails.Transfer(trackedUsd, 1_000, budget2, 400_000, null), null, emptySet()),
        )
        operations.create(
            OperationInput(nov10, OperationDetails.Transfer(budget1, 7_000, budget2, 7_000, null), null, emptySet()),
        )
        operations.create(
            OperationInput(nov10, OperationDetails.Transfer(trackedDeposit, 9_000, trackedUsd, 20, null), null, emptySet()),
        )
        operations.create(OperationInput(nov10, OperationDetails.Expense(trackedDeposit, 8_000, food, null), null, emptySet()))
        operations.create(
            OperationInput(dec5, OperationDetails.Debt(budget1, 20_000, DebtDirection.GIVEN, counterparty), null, emptySet()),
        )
        operations.create(
            OperationInput(dec5, OperationDetails.Debt(budget2, 70_000, DebtDirection.RECEIVED, counterparty), null, emptySet()),
        )
        operations.create(OperationInput(nov10, OperationDetails.Expense(budgetUsd, 1_000, food, null), null, emptySet()))
        operations.create(
            OperationInput(nov10, OperationDetails.Transfer(budget2, 11_000, trackedDeposit, 11_000, food), null, emptySet()),
        )
        val deletedId = operations.create(
            OperationInput(nov10, OperationDetails.Expense(budget1, 99_000, food, null), null, emptySet()),
        )
        operations.delete(deletedId)
        val expected = listOf(
            BudgetFlow(november, OperationKind.EXPENSE, FlowDirection.OUTFLOW, food, Money(15_000, AMD)),
            BudgetFlow(november, OperationKind.EXPENSE, FlowDirection.OUTFLOW, food, Money(1_000, USD)),
            BudgetFlow(november, OperationKind.INCOME, FlowDirection.INFLOW, salary, Money(500_000, AMD)),
            BudgetFlow(november, OperationKind.TRANSFER, FlowDirection.INFLOW, null, Money(400_000, AMD)),
            BudgetFlow(november, OperationKind.TRANSFER, FlowDirection.OUTFLOW, null, Money(30_000, AMD)),
            BudgetFlow(november, OperationKind.TRANSFER, FlowDirection.OUTFLOW, food, Money(11_000, AMD)),
            BudgetFlow(december, OperationKind.DEBT, FlowDirection.INFLOW, null, Money(70_000, AMD)),
            BudgetFlow(december, OperationKind.DEBT, FlowDirection.OUTFLOW, null, Money(20_000, AMD)),
        )

        // Do
        val actual = repository.observeBudgetFlows().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN allocation set again with external ref EXPECT ref attached to existing row`() = runTest(dispatcher) {
        // Prepare
        ids.clear()
        ids.addAll(listOf(foodUuid, salaryUuid, allocationUuid1, allocationUuid2))
        createCategories()
        val expected = zmAllocation
        repository.setAllocations(listOf(AllocationChange(food, november, Money(50_000, AMD))))

        // Do
        repository.setAllocations(listOf(AllocationChange(food, november, Money(70_000, AMD), zmAllocation)))
        val actual = repository.observeAllocations(november, november).first().single().externalRef

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN allocation deleted EXPECT findAllocationByExternalRef still returns it with deletedAt`() =
        runTest(dispatcher) {
            // Prepare
            ids.clear()
            ids.addAll(listOf(foodUuid, salaryUuid, allocationUuid1))
            createCategories()
            val expected = NOW
            repository.setAllocations(listOf(AllocationChange(food, november, Money(50_000, AMD), zmAllocation)))
            driver.execute(
                null,
                "UPDATE budget_allocation SET deleted_at = ${NOW.toEpochMilliseconds()} WHERE id = '$allocationUuid1'",
                0,
            )

            // Do
            val actual = repository.findAllocationByExternalRef(zmAllocation)?.meta?.deletedAt

            // Check
            assertEquals(expected, actual)
        }

    @Test
    fun `WHEN allocation set again without external ref EXPECT existing ref kept`() = runTest(dispatcher) {
        // Prepare
        ids.clear()
        ids.addAll(listOf(foodUuid, salaryUuid, allocationUuid1, allocationUuid2))
        createCategories()
        val expected = listOf(
            BudgetAllocation(
                id = BudgetAllocationId(allocationUuid1),
                categoryId = food,
                month = november,
                amount = Money(70_000, AMD),
                externalRef = zmAllocation,
                meta = RecordMeta(NOW, NOW, null, authorId),
            ),
        )
        repository.setAllocations(listOf(AllocationChange(food, november, Money(50_000, AMD), zmAllocation)))

        // Do
        repository.setAllocations(listOf(AllocationChange(food, november, Money(70_000, AMD))))
        val actual = repository.observeAllocations(november, november).first()

        // Check
        assertEquals(expected, actual)
    }
}
