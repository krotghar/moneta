package app.moneta.core.database

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.internal.RecordWriter
import app.moneta.core.database.repository.SqlAccountRepository
import app.moneta.core.database.repository.SqlBankRateRepository
import app.moneta.core.database.repository.SqlHiddenRecurringPatternRepository
import app.moneta.core.database.repository.SqlOperationRepository
import app.moneta.core.database.repository.SqlRecurringOperationRepository
import app.moneta.core.database.repository.SqlSavingsGoalRepository
import app.moneta.core.model.account.goal.SavingsGoalInput
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.PaymentSystem
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.RecurringPatternKey
import app.moneta.core.model.rate.Bank
import app.moneta.core.model.rate.BankRate
import app.moneta.core.model.rate.BankRateType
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
    private val database = MonetaDatabase(driver)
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
        MonetaDatabase.Schema.migrate(driver, 1, MonetaDatabase.Schema.version)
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
    fun `WHEN schema 1 migrated EXPECT goal envelopes writable on the deposit`() = runTest(dispatcher) {
        // Prepare
        migrateFromSchema1()
        val goals = SqlSavingsGoalRepository(database, writer, { Uuid.parse("00000000-0000-0000-0000-0000000000e1") }, dispatcher)
        val expected = listOf("Отпуск")

        // Do
        goals.create(AccountId(depositUuid), SavingsGoalInput("Отпуск", 100_000, null))
        val actual = goals.observeGoals().first().map { it.name }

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

private val recurringUuid = Uuid.parse("00000000-0000-0000-0000-000000000071")
private val withOperationsUuid = Uuid.parse("00000000-0000-0000-0000-000000000072")
private val deletedRuleUuid = Uuid.parse("00000000-0000-0000-0000-000000000073")

class MigrationFromSchema3Test {
    private val file: File = Files.createTempFile("schema3", ".db").toFile().also { copy ->
        File("src/commonMain/sqldelight/databases/3.db").copyTo(copy, overwrite = true)
    }
    private val driver = JdbcSqliteDriver("jdbc:sqlite:${file.absolutePath}", Properties().apply { put("foreign_keys", "true") })
    private val database = MonetaDatabase(driver)
    private val dispatcher = StandardTestDispatcher()
    private val clock = object : Clock {
        override fun now() = NOW
    }
    private val writer = RecordWriter(database, clock, { authorId }, dispatcher)
    private val recurring = SqlRecurringOperationRepository(database, writer, { Uuid.random() }, dispatcher)

    private fun migrateFromSchema3() {
        driver.execute(
            null,
            "INSERT INTO account (id, name, type, currency, in_budget, archived, start_balance, start_date, created_at, " +
                "updated_at, author_id) VALUES ('$accountUuid', 'Card', 'CARD', 'AMD', 1, 0, 0, 20260101, 1, 1, '${authorId.value}')",
            0,
        )
        driver.execute(
            null,
            "INSERT INTO recurring_operation (id, kind, outcome_account_id, outcome_amount, start_date, interval_unit, " +
                "interval_step, created_at, updated_at, author_id) VALUES ('$recurringUuid', 'EXPENSE', '$accountUuid', " +
                "150000, 20261210, 'MONTH', 1, 1, 1, '${authorId.value}')",
            0,
        )
        driver.execute(
            null,
            "INSERT INTO recurring_operation (id, kind, outcome_account_id, outcome_amount, start_date, interval_unit, " +
                "interval_step, created_at, updated_at, author_id) VALUES ('$withOperationsUuid', 'EXPENSE', '$accountUuid', " +
                "150000, 20260131, 'MONTH', 1, 1, 1, '${authorId.value}')",
            0,
        )
        driver.execute(
            null,
            "INSERT INTO recurring_operation (id, kind, outcome_account_id, outcome_amount, start_date, interval_unit, " +
                "interval_step, created_at, updated_at, deleted_at, author_id) VALUES ('$deletedRuleUuid', 'EXPENSE', " +
                "'$accountUuid', 150000, 20260131, 'MONTH', 1, 1, 1, 2, '${authorId.value}')",
            0,
        )
        listOf(
            "'00000000-0000-0000-0000-000000000081', 20261130, NULL",
            "'00000000-0000-0000-0000-000000000082', 20261231, NULL",
            "'00000000-0000-0000-0000-000000000083', 20270215, 5",
        ).forEach { row ->
            val (id, date, deletedAt) = row.split(", ")
            driver.execute(
                null,
                "INSERT INTO operation (id, kind, date, outcome_account_id, outcome_amount, recurring_operation_id, " +
                    "created_at, updated_at, deleted_at, author_id) VALUES ($id, 'EXPENSE', $date, '$accountUuid', 150000, " +
                    "'$withOperationsUuid', 1, 1, $deletedAt, '${authorId.value}')",
                0,
            )
        }
        MonetaDatabase.Schema.migrate(driver, 3, MonetaDatabase.Schema.version)
    }

    @AfterTest
    fun tearDown() {
        driver.close()
        file.delete()
    }

    @Test
    fun `WHEN schema 3 migrated EXPECT old rule read without weekdays`() = runTest(dispatcher) {
        // Prepare
        migrateFromSchema3()
        val expected = RecurrenceRule(LocalDate(2026, 12, 10), null, PeriodUnit.MONTH, 1)

        // Do
        val actual = recurring.observeRecurringOperation(RecurringOperationId(recurringUuid)).first()?.rule

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN schema 3 migrated EXPECT rule with operations tracked from the day after the last live one`() = runTest(dispatcher) {
        // Prepare
        migrateFromSchema3()
        val expected = LocalDate(2027, 1, 1)

        // Do
        val actual = recurring.observeRecurringOperation(RecurringOperationId(withOperationsUuid)).first()?.trackFrom

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN schema 3 migrated EXPECT rule without operations tracked from the migration day`() = runTest(dispatcher) {
        // Prepare
        migrateFromSchema3()
        val migrationDayAtLeast = LocalDate(2026, 12, 1)
        val expected = true

        // Do
        val trackFrom = recurring.observeRecurringOperation(RecurringOperationId(recurringUuid)).first()?.trackFrom
        val actual = trackFrom != null && trackFrom >= migrationDayAtLeast

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN schema 3 migrated EXPECT deleted rule left without track from`() = runTest(dispatcher) {
        // Prepare
        migrateFromSchema3()
        val expected = null

        // Do
        val actual = driver.executeQuery(
            null,
            "SELECT track_from FROM recurring_operation WHERE id = '$deletedRuleUuid'",
            { cursor ->
                check(cursor.next().value)
                QueryResult.Value(cursor.getLong(0))
            },
            0,
        ).value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN schema 3 migrated EXPECT occurrence table writable`() = runTest(dispatcher) {
        // Prepare
        migrateFromSchema3()
        val expected = setOf(OccurrenceKey(RecurringOperationId(recurringUuid), LocalDate(2026, 12, 10)))

        // Do
        recurring.skip(RecurringOperationId(recurringUuid), LocalDate(2026, 12, 10))
        val actual = recurring.observeHandled().first()

        // Check
        assertEquals(expected, actual)
    }
}

class MigrationFromSchema4Test {
    private val file: File = Files.createTempFile("schema4", ".db").toFile().also { copy ->
        File("src/commonMain/sqldelight/databases/4.db").copyTo(copy, overwrite = true)
    }
    private val driver = JdbcSqliteDriver("jdbc:sqlite:${file.absolutePath}", Properties().apply { put("foreign_keys", "true") })
    private val database = MonetaDatabase(driver)

    @AfterTest
    fun tearDown() {
        driver.close()
        file.delete()
    }

    @Test
    fun `WHEN schema 4 migrated EXPECT sync tables writable and existing rows kept`() {
        // Prepare
        driver.execute(
            null,
            "INSERT INTO account (id, name, type, currency, in_budget, archived, start_balance, start_date, created_at, " +
                "updated_at, author_id) VALUES ('$accountUuid', 'Card', 'CARD', 'AMD', 1, 0, 0, 20260101, 1, 1, '${authorId.value}')",
            0,
        )
        MonetaDatabase.Schema.migrate(driver, 4, MonetaDatabase.Schema.version)
        val expected = Triple("{}", "{}", "Card")

        // Do
        val q = database.syncQueries
        q.insertShadow("ACCOUNT", accountUuid.toString(), "{}")
        q.insertOutbox("ACCOUNT", accountUuid.toString(), "{}", 0)
        q.insertInbox(1, "ACCOUNT", accountUuid.toString(), "{}")
        val actual = Triple(
            q.selectShadow("ACCOUNT", accountUuid.toString()).executeAsOne(),
            q.selectOutbox("ACCOUNT", accountUuid.toString()).executeAsOne().fields,
            q.accountById(accountUuid.toString()).executeAsOne().name,
        )

        // Check
        assertEquals(expected, actual)
    }
}

class MigrationFromSchema5Test {
    private val file: File = Files.createTempFile("schema5", ".db").toFile().also { copy ->
        File("src/commonMain/sqldelight/databases/5.db").copyTo(copy, overwrite = true)
    }
    private val driver = JdbcSqliteDriver("jdbc:sqlite:${file.absolutePath}", Properties().apply { put("foreign_keys", "true") })
    private val database = MonetaDatabase(driver)

    @AfterTest
    fun tearDown() {
        driver.close()
        file.delete()
    }

    @Test
    fun `WHEN schema 5 migrated EXPECT account kept without goal and loan plan`() {
        // Prepare
        driver.execute(
            null,
            "INSERT INTO account (id, name, type, currency, in_budget, archived, start_balance, start_date, created_at, " +
                "updated_at, author_id) VALUES ('$accountUuid', 'Card', 'CARD', 'AMD', 1, 0, 0, 20260101, 1, 1, '${authorId.value}')",
            0,
        )
        MonetaDatabase.Schema.migrate(driver, 5, MonetaDatabase.Schema.version)
        val expected = listOf<Any?>(null, null, null, null, null)

        // Do
        val row = database.accountQueries.selectById(accountUuid.toString()).executeAsOne()
        val actual = listOf<Any?>(row.goal_amount, row.goal_date, row.loan_amount, row.loan_payment_kind, row.loan_payment)

        // Check
        assertEquals(expected, actual)
    }
}

class MigrationFromSchema6Test {
    private val file: File = Files.createTempFile("schema6", ".db").toFile().also { copy ->
        File("src/commonMain/sqldelight/databases/6.db").copyTo(copy, overwrite = true)
    }
    private val driver = JdbcSqliteDriver("jdbc:sqlite:${file.absolutePath}", Properties().apply { put("foreign_keys", "true") })
    private val database = MonetaDatabase(driver)

    @AfterTest
    fun tearDown() {
        driver.close()
        file.delete()
    }

    @Test
    fun `WHEN schema 6 migrated EXPECT old operation read as not reconciled`() {
        // Prepare
        schema1Rows.forEach { driver.execute(null, it, 0) }
        MonetaDatabase.Schema.migrate(driver, 6, MonetaDatabase.Schema.version)
        val expected = false

        // Do
        val actual = database.operationQueries.selectById(oldOperationUuid.toString()).executeAsOne().reconciled == 1L

        // Check
        assertEquals(expected, actual)
    }
}

class MigrationFromSchema7Test {
    private val file: File = Files.createTempFile("schema7", ".db").toFile().also { copy ->
        File("src/commonMain/sqldelight/databases/7.db").copyTo(copy, overwrite = true)
    }
    private val driver = JdbcSqliteDriver("jdbc:sqlite:${file.absolutePath}", Properties().apply { put("foreign_keys", "true") })

    @AfterTest
    fun tearDown() {
        driver.close()
        file.delete()
    }

    @Test
    fun `WHEN schema 7 migrated EXPECT inbox record delete uses the record index`() {
        // Prepare
        MonetaDatabase.Schema.migrate(driver, 7, MonetaDatabase.Schema.version)
        val expected = listOf("SEARCH sync_inbox USING INDEX sync_inbox_record (entity_type=? AND record_id=?)")

        // Do
        val actual = driver.executeQuery(
            identifier = null,
            sql = "EXPLAIN QUERY PLAN DELETE FROM sync_inbox WHERE entity_type = 'OPERATION' AND record_id = 'x'",
            mapper = { cursor ->
                val details = mutableListOf<String>()
                while (cursor.next().value) details += cursor.getString(3).orEmpty()
                QueryResult.Value(details)
            },
            parameters = 0,
        ).value

        // Check
        assertEquals(expected, actual)
    }
}
