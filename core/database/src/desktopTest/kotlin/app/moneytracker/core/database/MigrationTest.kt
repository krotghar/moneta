package app.moneytracker.core.database

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.database.internal.RecordWriter
import app.moneytracker.core.database.repository.SqlAccountRepository
import app.moneytracker.core.database.repository.SqlBankRateRepository
import app.moneytracker.core.database.repository.SqlHiddenRecurringPatternRepository
import app.moneytracker.core.database.repository.SqlOperationRepository
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.account.PaymentSystem
import app.moneytracker.core.model.common.AuthorId
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.ConversionSource
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.core.model.operation.OperationInput
import app.moneytracker.core.model.recurring.RecurringPatternKey
import app.moneytracker.core.model.rate.Bank
import app.moneytracker.core.model.rate.BankRate
import app.moneytracker.core.model.rate.BankRateType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import java.io.File
import java.nio.file.Files
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val NOW = Instant.fromEpochMilliseconds(1_796_140_000_000)
private val authorId = AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa"))
private val accountUuid = Uuid.parse("00000000-0000-0000-0000-000000000011")
private val oldOperationUuid = Uuid.parse("00000000-0000-0000-0000-000000000021")
private val newOperationUuid = Uuid.parse("00000000-0000-0000-0000-000000000022")
private val depositUuid = Uuid.parse("00000000-0000-0000-0000-000000000012")
private val loanUuid = Uuid.parse("00000000-0000-0000-0000-000000000013")
private val account = AccountId(accountUuid)
private val dec1 = LocalDate(2026, 12, 1)
private val USD = CurrencyCode("USD")

/** A row of every changed table as schema 1 stored it, before the migration. */
private val schema1Rows = listOf(
    "INSERT INTO account (id, name, type, currency, in_budget, archived, start_balance, start_date, created_at, " +
        "updated_at, author_id) VALUES ('$accountUuid', 'Card', 'CARD', 'AMD', 1, 0, 0, 20260101, 1, 1, '${authorId.value}')",
    "INSERT INTO account (id, name, type, currency, in_budget, archived, start_balance, start_date, created_at, " +
        "updated_at, author_id) VALUES ('$depositUuid', 'Deposit', 'DEPOSIT', 'AMD', 0, 0, 0, 20260101, 1, 1, '${authorId.value}')",
    "INSERT INTO account (id, name, type, currency, in_budget, archived, start_balance, start_date, created_at, " +
        "updated_at, author_id) VALUES ('$loanUuid', 'Loan', 'LOAN', 'AMD', 0, 0, 0, 20260101, 1, 1, '${authorId.value}')",
    "INSERT INTO operation (id, kind, date, outcome_account_id, outcome_amount, created_at, updated_at, author_id) " +
        "VALUES ('$oldOperationUuid', 'EXPENSE', 20261130, '$accountUuid', 150000, 1, 1, '${authorId.value}')",
)

private val purchaseInDollars = OperationInput(
    date = dec1,
    details = OperationDetails.Expense(account, 906_250, null, null, Money(2_500, USD), ConversionSource.BANK_CARD),
    comment = null,
    tagIds = emptySet(),
)
private val ardshinUsd = BankRate(
    dec1, Bank.ARDSHINBANK, BankRateType.NONCASH, USD, FixedDecimal.parse("358"), FixedDecimal.parse("362.5"), NOW,
)

class MigrationTest {
    private val file: File = Files.createTempFile("schema1", ".db").toFile().also { copy ->
        File("src/commonMain/sqldelight/databases/1.db").copyTo(copy, overwrite = true)
    }
    private val driver = JdbcSqliteDriver("jdbc:sqlite:${file.absolutePath}", Properties().apply { put("foreign_keys", "true") })
    private val database = MoneyTrackerDatabase(driver)
    private val dispatcher = StandardTestDispatcher()
    private val clock = object : Clock {
        override fun now() = NOW
    }
    private val ids = ArrayDeque(listOf(newOperationUuid))
    private val writer = RecordWriter(database, clock, { authorId }, dispatcher)
    private val accounts = SqlAccountRepository(database, writer, { ids.removeFirst() }, dispatcher)
    private val operations = SqlOperationRepository(database, writer, { ids.removeFirst() }, dispatcher)
    private val bankRates = SqlBankRateRepository(database, dispatcher)
    private val hiddenPatterns = SqlHiddenRecurringPatternRepository(database, writer, dispatcher)

    private fun migrateFromSchema1() {
        schema1Rows.forEach { driver.execute(null, it, 0) }
        MoneyTrackerDatabase.Schema.migrate(driver, 1, MoneyTrackerDatabase.Schema.version)
    }

    @AfterTest
    fun tearDown() {
        driver.close()
        file.delete()
    }

    @Test
    fun `WHEN schema 1 migrated EXPECT old operation read without original amount`() = runTest(dispatcher) {
        // Prepare
        migrateFromSchema1()
        val expected = OperationDetails.Expense(account, 150_000, null, null)

        // Do
        val actual = operations.observeOperation(OperationId(oldOperationUuid)).first()?.details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN schema 1 migrated EXPECT old account without rate settings`() = runTest(dispatcher) {
        // Prepare
        migrateFromSchema1()
        val expected = null to null

        // Do
        val migrated = accounts.observeAccount(account).first()
        val actual = migrated?.rateBank to migrated?.paymentSystem

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN schema 1 migrated EXPECT new columns and bank rate table writable`() = runTest(dispatcher) {
        // Prepare
        migrateFromSchema1()
        val expected = Triple(purchaseInDollars.details, Bank.ARDSHINBANK to PaymentSystem.VISA, listOf(ardshinUsd))

        // Do
        val id = operations.create(purchaseInDollars)
        accounts.updateRateSettings(account, Bank.ARDSHINBANK, PaymentSystem.VISA)
        bankRates.saveSnapshot(dec1, listOf(ardshinUsd))
        val migratedAccount = accounts.observeAccount(account).first()
        val actual = Triple(
            operations.observeOperation(id).first()?.details,
            migratedAccount?.rateBank to migratedAccount?.paymentSystem,
            bankRates.snapshot(Bank.ARDSHINBANK, dec1),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN schema 1 migrated EXPECT card and deposit counted and loan not counted in savings`() = runTest(dispatcher) {
        // Prepare
        migrateFromSchema1()
        val expected = listOf(true, true, false)

        // Do
        val actual = listOf(account, AccountId(depositUuid), AccountId(loanUuid)).map { accounts.observeAccount(it).first()?.countInSavings }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN schema 1 migrated EXPECT hidden patterns writable`() = runTest(dispatcher) {
        // Prepare
        migrateFromSchema1()
        val key = RecurringPatternKey("-|netflix|USD|MONTH")
        val expected = setOf(key)

        // Do
        hiddenPatterns.hide(key)
        val actual = hiddenPatterns.observeHidden().first()

        // Check
        assertEquals(expected, actual)
    }
}
