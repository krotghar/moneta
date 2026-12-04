package app.moneta.core.database

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.internal.RecordWriter
import app.moneta.core.database.repository.SqlAccountRepository
import app.moneta.core.database.repository.SqlOperationRepository
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountBalance
import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.LoanPaymentKind
import app.moneta.core.model.account.LoanPlan
import app.moneta.core.model.account.PaymentSystem
import app.moneta.core.model.account.LoanTerms
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.ExternalSource
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import app.moneta.core.model.rate.Bank
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val T1 = Instant.fromEpochMilliseconds(1_700_000_000_000)
private val T2 = Instant.fromEpochMilliseconds(1_700_000_500_000)
private val authorId = AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa"))
private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val otherAuthorId = AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000bbbb"))

private val accountUuid1 = Uuid.parse("00000000-0000-0000-0000-000000000011")
private val accountUuid2 = Uuid.parse("00000000-0000-0000-0000-000000000012")
private val operationUuid1 = Uuid.parse("00000000-0000-0000-0000-000000000021")
private val operationUuid2 = Uuid.parse("00000000-0000-0000-0000-000000000022")
private val operationUuid3 = Uuid.parse("00000000-0000-0000-0000-000000000023")
private val operationUuid4 = Uuid.parse("00000000-0000-0000-0000-000000000024")

private val wallet = AccountInput(
    name = "Wallet",
    type = AccountType.CASH,
    currency = AMD,
    inBudget = true,
    archived = false,
    startBalanceMinor = -10_000,
    startDate = LocalDate(2026, 1, 1),
    loanTerms = null,
)
private val walletInDollars = wallet.copy(currency = USD)
private val accountNamedLowerCase = wallet.copy(name = "арбуз")
private val accountNamedUpperCase = wallet.copy(name = "Борщ")
private val accountNamedLate = wallet.copy(name = "вода")
private val renamedWallet = wallet.copy(name = "Main wallet", archived = true)
private val savings = wallet.copy(name = "Savings", startBalanceMinor = 50_000)
private val deposit = AccountInput(
    name = "Term deposit",
    type = AccountType.DEPOSIT,
    currency = AMD,
    inBudget = false,
    archived = false,
    startBalanceMinor = 1_000_000,
    startDate = LocalDate(2026, 2, 1),
    loanTerms = LoanTerms(
        interestRatePercent = FixedDecimal.parse("9.25"),
        startDate = LocalDate(2026, 2, 1),
        periodCount = 12,
        periodUnit = PeriodUnit.MONTH,
        capitalization = true,
        payoffStep = 1,
        payoffUnit = PeriodUnit.MONTH,
    ),
)
private val loan = deposit.copy(name = "Loan", type = AccountType.LOAN)
private val goal = AccountGoal(2_000_000, LocalDate(2027, 6, 1))
private val goalWithoutDate = AccountGoal(3_000_000, null)
private val loanPlan = LoanPlan(5_000_000, LoanPaymentKind.DIFFERENTIATED, 120_000)
private val loanPlanWithoutPayment = LoanPlan(4_000_000, LoanPaymentKind.ANNUITY, null)
private val walletRef = ExternalRef(ExternalSource.ZENMONEY, "zm-account-1")

class AccountRepositoryTest {
    private var currentTime = T1
    private var currentAuthor = authorId
    private val ids = ArrayDeque(
        listOf(accountUuid1, accountUuid2, operationUuid1, operationUuid2, operationUuid3, operationUuid4),
    )
    private val driver = JdbcSqliteDriver(
        JdbcSqliteDriver.IN_MEMORY,
        Properties().apply { put("foreign_keys", "true") },
        MonetaDatabase.Schema,
    )
    private val database = MonetaDatabase(driver)
    private val dispatcher = StandardTestDispatcher()
    private val clock = object : Clock {
        override fun now() = currentTime
    }
    private val writer = RecordWriter(database, clock, { currentAuthor }, dispatcher)
    private val repository = SqlAccountRepository(database, writer, { ids.removeFirst() }, dispatcher)
    private val operations = SqlOperationRepository(database, writer, { ids.removeFirst() }, dispatcher)

    @AfterTest
    fun tearDown() {
        driver.close()
    }

    @Test
    fun `WHEN account created EXPECT it is observed with meta`() = runTest(dispatcher) {
        // Prepare
        val expected = Account(
            id = AccountId(accountUuid1),
            name = "Wallet",
            type = AccountType.CASH,
            currency = AMD,
            inBudget = true,
            archived = false,
            startBalance = Money(-10_000, AMD),
            startDate = LocalDate(2026, 1, 1),
            loanTerms = null,
            externalRef = walletRef,
            meta = RecordMeta(T1, T1, null, authorId),
        )

        // Do
        val id = repository.create(wallet, walletRef)
        val actual = repository.observeAccount(id).first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account updated EXPECT updatedAt changed and createdAt with externalRef kept`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(wallet, walletRef)
        currentTime = T2
        val expected = Account(
            id = id,
            name = "Main wallet",
            type = AccountType.CASH,
            currency = AMD,
            inBudget = true,
            archived = true,
            startBalance = Money(-10_000, AMD),
            startDate = LocalDate(2026, 1, 1),
            loanTerms = null,
            externalRef = walletRef,
            meta = RecordMeta(T1, T2, null, authorId),
        )

        // Do
        repository.update(id, renamedWallet)
        val actual = repository.observeAccount(id).first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account deleted EXPECT it is not observed`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(wallet)
        val expected = emptyList<Account>()

        // Do
        repository.delete(id)
        val actual = repository.observeAccounts().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account with live operation deleted EXPECT Conflict`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(wallet)
        operations.create(
            OperationInput(
                date = LocalDate(2026, 3, 1),
                details = OperationDetails.Expense(id, 1_000, null, null),
                comment = null,
                tagIds = emptySet(),
            ),
        )

        // Do / Check
        assertFailsWith<DomainException.Conflict> { repository.delete(id) }
    }

    @Test
    fun `WHEN account searched by external ref EXPECT its id`() = runTest(dispatcher) {
        // Prepare
        val expected = AccountId(accountUuid1)
        repository.create(wallet, walletRef)

        // Do
        val actual = repository.findByExternalRef(walletRef)?.id

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN balances observed EXPECT start balance plus income minus outcome`() = runTest(dispatcher) {
        // Prepare
        val walletId = repository.create(wallet)
        val savingsId = repository.create(savings)
        operations.create(
            OperationInput(LocalDate(2026, 3, 1), OperationDetails.Income(walletId, 5_000, null, null), null, emptySet()),
        )
        operations.create(
            OperationInput(LocalDate(2026, 3, 2), OperationDetails.Expense(walletId, 3_000, null, null), null, emptySet()),
        )
        operations.create(
            OperationInput(
                LocalDate(2026, 3, 3),
                OperationDetails.Transfer(savingsId, 2_000, walletId, 2_000, null),
                null,
                emptySet(),
            ),
        )
        val expected = setOf(
            AccountBalance(walletId, Money(-6_000, AMD)),
            AccountBalance(savingsId, Money(48_000, AMD)),
        )

        // Do
        val actual = repository.observeBalances(asOf = null).first().toSet()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN balances observed as of a date EXPECT operations after it are not counted`() = runTest(dispatcher) {
        // Prepare
        val walletId = repository.create(wallet)
        operations.create(
            OperationInput(LocalDate(2026, 3, 1), OperationDetails.Income(walletId, 5_000, null, null), null, emptySet()),
        )
        operations.create(
            OperationInput(LocalDate(2026, 3, 2), OperationDetails.Expense(walletId, 3_000, null, null), null, emptySet()),
        )
        operations.create(
            OperationInput(LocalDate(2026, 3, 25), OperationDetails.Income(walletId, 70_000, null, null), null, emptySet()),
        )
        val expected = listOf(AccountBalance(walletId, Money(wallet.startBalanceMinor + 5_000 - 3_000, AMD)))

        // Do
        val actual = repository.observeBalances(asOf = LocalDate(2026, 3, 2)).first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account created EXPECT observer receives updated list`() = runTest(dispatcher) {
        // Prepare
        val observed = async { repository.observeAccounts().take(2).toList() }
        runCurrent()

        // Do
        val id = repository.create(wallet)
        val actual = observed.await().map { accounts -> accounts.map { it.id } }

        // Check
        val expected = listOf(emptyList(), listOf(id))
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account created updated and deleted EXPECT three change log entries`() = runTest(dispatcher) {
        // Prepare
        val key = accountUuid1.toString()
        val time = T1.toEpochMilliseconds()
        val expected = listOf(
            Change_log(1, "ACCOUNT", key, "CREATE", time, 0),
            Change_log(2, "ACCOUNT", key, "UPDATE", time, 0),
            Change_log(3, "ACCOUNT", key, "DELETE", time, 0),
        )

        // Do
        val id = repository.create(wallet)
        repository.update(id, renamedWallet)
        repository.delete(id)
        val actual = database.changeLogQueries.selectAll().executeAsList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account with loan terms created EXPECT terms restored`() = runTest(dispatcher) {
        // Prepare
        val expected = deposit.loanTerms

        // Do
        val id = repository.create(deposit)
        val actual = repository.observeAccount(id).first()?.loanTerms

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account deleted EXPECT findByExternalRef still returns it with deletedAt`() = runTest(dispatcher) {
        // Prepare
        val expected = Account(
            id = AccountId(accountUuid1),
            name = "Wallet",
            type = AccountType.CASH,
            currency = AMD,
            inBudget = true,
            archived = false,
            startBalance = Money(-10_000, AMD),
            startDate = LocalDate(2026, 1, 1),
            loanTerms = null,
            externalRef = walletRef,
            meta = RecordMeta(T1, T1, T1, authorId),
        )
        val id = repository.create(wallet, walletRef)

        // Do
        repository.delete(id)
        val actual = repository.findByExternalRef(walletRef)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN currency of account with operation changed EXPECT Conflict`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(wallet)
        operations.create(
            OperationInput(LocalDate(2026, 3, 1), OperationDetails.Expense(id, 1_000, null, null), null, emptySet()),
        )

        // Do / Check
        assertFailsWith<DomainException.Conflict> { repository.update(id, walletInDollars) }
    }

    @Test
    fun `WHEN currency of account without operations changed EXPECT new currency`() = runTest(dispatcher) {
        // Prepare
        val expected = USD
        val id = repository.create(wallet)

        // Do
        repository.update(id, walletInDollars)
        val actual = repository.observeAccount(id).first()?.currency

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN accounts observed EXPECT names ordered case-insensitively`() = runTest(dispatcher) {
        // Prepare
        val expected = listOf("арбуз", "Борщ", "вода")
        repository.create(accountNamedLate)
        repository.create(accountNamedUpperCase)
        repository.create(accountNamedLowerCase)

        // Do
        val actual = repository.observeAccounts().first().map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account updated by another author EXPECT creator kept as author`() = runTest(dispatcher) {
        // Prepare
        val expected = authorId
        val id = repository.create(wallet)
        currentAuthor = otherAuthorId

        // Do
        repository.update(id, renamedWallet)
        val actual = repository.observeAccount(id).first()?.meta?.authorId

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rate settings updated EXPECT bank and payment system observed`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(wallet)
        currentTime = T2
        val expected = Triple(Bank.ARDSHINBANK, PaymentSystem.VISA, T2)

        // Do
        repository.updateRateSettings(id, Bank.ARDSHINBANK, PaymentSystem.VISA)
        val account = repository.observeAccount(id).first()
        val actual = Triple(account?.rateBank, account?.paymentSystem, account?.meta?.updatedAt)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account updated from input EXPECT rate settings kept`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(wallet)
        repository.updateRateSettings(id, Bank.INECOBANK, PaymentSystem.MASTERCARD)
        val expected = Bank.INECOBANK to PaymentSystem.MASTERCARD

        // Do
        repository.update(id, renamedWallet)
        val account = repository.observeAccount(id).first()
        val actual = account?.rateBank to account?.paymentSystem

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rate settings cleared EXPECT no bank and no payment system`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(wallet)
        repository.updateRateSettings(id, Bank.ACBA, PaymentSystem.VISA)
        val expected = null to null

        // Do
        repository.updateRateSettings(id, null, null)
        val account = repository.observeAccount(id).first()
        val actual = account?.rateBank to account?.paymentSystem

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN card created EXPECT counted in savings`() = runTest(dispatcher) {
        // Prepare
        val expected = true

        // Do
        val id = repository.create(wallet)
        val actual = repository.observeAccount(id).first()?.countInSavings

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit created EXPECT counted in savings`() = runTest(dispatcher) {
        // Prepare
        val expected = true

        // Do
        val id = repository.create(deposit)
        val actual = repository.observeAccount(id).first()?.countInSavings

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN loan created EXPECT not counted in savings`() = runTest(dispatcher) {
        // Prepare
        val expected = false

        // Do
        val id = repository.create(loan)
        val actual = repository.observeAccount(id).first()?.countInSavings

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN flag updated EXPECT it is observed and logged`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(wallet)
        currentTime = T2
        val key = accountUuid1.toString()
        val expected = Triple(
            false,
            T2,
            listOf(
                Change_log(1, "ACCOUNT", key, "CREATE", T1.toEpochMilliseconds(), 0),
                Change_log(2, "ACCOUNT", key, "UPDATE", T2.toEpochMilliseconds(), 0),
            ),
        )

        // Do
        repository.updateCountInSavings(id, false)
        val account = repository.observeAccount(id).first()
        val actual = Triple(account?.countInSavings, account?.meta?.updatedAt, database.changeLogQueries.selectAll().executeAsList())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account updated by input EXPECT flag kept`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(wallet)
        repository.updateCountInSavings(id, false)
        val expected = false

        // Do
        repository.update(id, renamedWallet)
        val actual = repository.observeAccount(id).first()?.countInSavings

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account created EXPECT no goal and no loan plan`() = runTest(dispatcher) {
        // Prepare
        val expected = Pair<AccountGoal?, LoanPlan?>(null, null)

        // Do
        val id = repository.create(loan)
        val account = repository.observeAccount(id).first()
        val actual = Pair(account?.goal, account?.loanPlan)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN planning set EXPECT goal and loan plan observed`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(loan)
        val expected = Pair<AccountGoal?, LoanPlan?>(goal, loanPlan)

        // Do
        repository.updatePlanning(id, goal, loanPlan)
        val account = repository.observeAccount(id).first()
        val actual = Pair(account?.goal, account?.loanPlan)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN goal without date and plan without payment set EXPECT them observed as is`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(loan)
        val expected = Pair<AccountGoal?, LoanPlan?>(goalWithoutDate, loanPlanWithoutPayment)

        // Do
        repository.updatePlanning(id, goalWithoutDate, loanPlanWithoutPayment)
        val account = repository.observeAccount(id).first()
        val actual = Pair(account?.goal, account?.loanPlan)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN planning cleared EXPECT goal and loan plan erased`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(loan)
        repository.updatePlanning(id, goal, loanPlan)
        val expected = Pair<AccountGoal?, LoanPlan?>(null, null)

        // Do
        repository.updatePlanning(id, null, null)
        val account = repository.observeAccount(id).first()
        val actual = Pair(account?.goal, account?.loanPlan)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account updated by input EXPECT goal and loan plan kept`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(loan)
        repository.updatePlanning(id, goal, loanPlan)
        val expected = Pair<AccountGoal?, LoanPlan?>(goal, loanPlan)

        // Do
        repository.update(id, loan.copy(name = "Renamed loan"))
        val account = repository.observeAccount(id).first()
        val actual = Pair(account?.goal, account?.loanPlan)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN planning updated EXPECT update logged and time moved`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(loan)
        currentTime = T2
        val key = accountUuid1.toString()
        val expected = Pair(
            T2,
            listOf(
                Change_log(1, "ACCOUNT", key, "CREATE", T1.toEpochMilliseconds(), 0),
                Change_log(2, "ACCOUNT", key, "UPDATE", T2.toEpochMilliseconds(), 0),
            ),
        )

        // Do
        repository.updatePlanning(id, goal, null)
        val actual = Pair(repository.observeAccount(id).first()?.meta?.updatedAt, database.changeLogQueries.selectAll().executeAsList())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN planning set for missing account EXPECT not found`() = runTest(dispatcher) {
        // Prepare
        val missing = AccountId(accountUuid2)

        // Do
        val actual = runCatching { repository.updatePlanning(missing, goal, null) }.exceptionOrNull()

        // Check
        assertEquals(true, actual is DomainException.NotFound)
    }
}
