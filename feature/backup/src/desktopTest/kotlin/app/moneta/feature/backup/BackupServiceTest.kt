package app.moneta.feature.backup

import app.cash.sqldelight.db.AfterVersion
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlSchema
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.budget.AllocationChange
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.BudgetRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.feature.backup.internal.queryStrings
import app.moneta.feature.backup.model.BackupError
import app.moneta.feature.backup.model.BackupException
import app.moneta.feature.backup.model.BackupInfo
import app.moneta.feature.backup.model.ExportTarget
import app.moneta.feature.backup.model.PreparedRestore
import app.moneta.feature.backup.model.RestoreSource
import app.moneta.feature.backup.platform.BackupPlatform
import app.moneta.feature.backup.platform.DesktopBackupPlatform
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.YearMonth
import org.koin.core.KoinApplication
import org.koin.dsl.koinApplication
import java.io.File
import java.util.Properties
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Clock
import kotlin.time.Instant

private val NOW = Instant.fromEpochMilliseconds(1_700_000_000_000)
private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val november = YearMonth(2026, 11)

private val drams = AccountInput("Drams", AccountType.CASH, AMD, true, false, 10_000, LocalDate(2026, 1, 1), null)
private val dollars = AccountInput("Dollars", AccountType.CARD, USD, true, false, 500, LocalDate(2026, 1, 1), null)
private val extraAccount = AccountInput("Extra", AccountType.CASH, AMD, false, false, 0, LocalDate(2026, 2, 1), null)
private val groceries = CategoryInput(null, "Groceries", CategoryKind.EXPENSE, false, null, null)

private val schemaV2 = object : SqlSchema<QueryResult.Value<Unit>> {
    override val version: Long = MonetaDatabase.Schema.version + 1

    override fun create(driver: SqlDriver): QueryResult.Value<Unit> {
        MonetaDatabase.Schema.create(driver)
        driver.execute(null, "CREATE TABLE migration_probe (value TEXT NOT NULL)", 0)
        return QueryResult.Unit
    }

    override fun migrate(
        driver: SqlDriver,
        oldVersion: Long,
        newVersion: Long,
        vararg callbacks: AfterVersion,
    ): QueryResult.Value<Unit> {
        driver.execute(null, "CREATE TABLE migration_probe (value TEXT NOT NULL)", 0)
        driver.execute(null, "INSERT INTO migration_probe VALUES ('migrated')", 0)
        return QueryResult.Unit
    }
}

private val schemaFailingMigrate = object : SqlSchema<QueryResult.Value<Unit>> {
    override val version: Long = MonetaDatabase.Schema.version + 1

    override fun create(driver: SqlDriver): QueryResult.Value<Unit> = MonetaDatabase.Schema.create(driver)

    override fun migrate(
        driver: SqlDriver,
        oldVersion: Long,
        newVersion: Long,
        vararg callbacks: AfterVersion,
    ): QueryResult.Value<Unit> = throw IllegalStateException("synthetic migration failure")
}

@OptIn(ExperimentalCoroutinesApi::class)
class BackupServiceTest {
    private val tmp = createTempDirectory("backup-service-test").toFile()
    private val out = File(tmp, "out")
    private val dispatcher = StandardTestDispatcher()
    private val clock = object : Clock {
        override fun now() = NOW
    }

    private val platformV1 = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@BackupServiceTest.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            "jdbc:sqlite:${File(tmp, "live1.db").absolutePath}",
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    private val platformV2 = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@BackupServiceTest.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            "jdbc:sqlite:${File(tmp, "live2.db").absolutePath}",
            Properties().apply { put("foreign_keys", "true") },
            schemaV2,
        )
    }
    private val appV1 = koinApplication { modules(databaseModule(platformV1)) }
    private val appV2 = koinApplication { modules(databaseModule(platformV2)) }
    private val driverV1 = appV1.koin.get<SqlDriver>()
    private val driverV2 = appV2.koin.get<SqlDriver>()
    private val serviceV1 = BackupService(
        driverV1, DesktopBackupPlatform(File(tmp, "work1"), dispatcher), MonetaDatabase.Schema, clock, { TimeZone.UTC },
    )
    private val serviceV2 = BackupService(
        driverV2, DesktopBackupPlatform(File(tmp, "work2"), dispatcher), schemaV2, clock, { TimeZone.UTC },
    )

    @AfterTest
    fun tearDown() {
        appV1.close()
        appV2.close()
        tmp.deleteRecursively()
    }

    private suspend fun seed(app: KoinApplication) {
        val accounts = app.koin.get<AccountRepository>()
        val categories = app.koin.get<CategoryRepository>()
        val operations = app.koin.get<OperationRepository>()
        val budget = app.koin.get<BudgetRepository>()
        val settings = app.koin.get<SettingsRepository>()
        val drams = accounts.create(drams)
        accounts.create(dollars)
        val groceries = categories.create(groceries)
        operations.create(
            OperationInput(LocalDate(2026, 3, 1), OperationDetails.Expense(drams, 1_500, groceries, null), null, emptySet()),
        )
        budget.setAllocations(listOf(AllocationChange(groceries, november, Money(50_000, AMD))))
        settings.setMainCurrency(AMD)
    }

    private suspend fun snapshot(app: KoinApplication): List<Any> = listOf(
        app.koin.get<AccountRepository>().observeAccounts().first(),
        app.koin.get<CategoryRepository>().observeCategories().first(),
        app.koin.get<OperationRepository>().observeOperations().first(),
        app.koin.get<BudgetRepository>().observeAllocations(november, november).first(),
        app.koin.get<SettingsRepository>().observeBudgetSettings().first(),
    )

    private suspend fun mutate(app: KoinApplication) {
        val operations = app.koin.get<OperationRepository>()
        app.koin.get<AccountRepository>().create(extraAccount)
        operations.delete(operations.observeOperations().first().first().id)
    }

    private suspend fun exportedFile(service: BackupService): File =
        File(out, service.export(ExportTarget.Directory(out.absolutePath)).fileName)

    private fun rawDriver(file: File): SqlDriver = JdbcSqliteDriver("jdbc:sqlite:${file.absolutePath}", Properties())

    private val failingInsertDriver: SqlDriver = object : SqlDriver by driverV1 {
        override fun execute(
            identifier: Int?,
            sql: String,
            parameters: Int,
            binders: (app.cash.sqldelight.db.SqlPreparedStatement.() -> Unit)?,
        ): QueryResult<Long> {
            check(!sql.startsWith("INSERT INTO \"operation\" ")) { "synthetic failure" }
            return driverV1.execute(identifier, sql, parameters, binders)
        }
    }

    private val failingService = BackupService(
        failingInsertDriver, DesktopBackupPlatform(File(tmp, "work3"), dispatcher), MonetaDatabase.Schema, clock,
        { TimeZone.UTC },
    )

    private val failingMigrationService = BackupService(
        driverV1, DesktopBackupPlatform(File(tmp, "work4"), dispatcher), schemaFailingMigrate, clock, { TimeZone.UTC },
    )

    @Test
    fun `WHEN backup exported and restored EXPECT same data as at export`() = runTest(dispatcher) {
        // Prepare
        seed(appV1)
        val expected = snapshot(appV1)
        val file = exportedFile(serviceV1)
        mutate(appV1)

        // Do
        val prepared = serviceV1.prepareRestore(RestoreSource(file.absolutePath))
        serviceV1.restore(prepared)
        val actual = snapshot(appV1)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN backup exported EXPECT backup info with export date and schema version`() = runTest(dispatcher) {
        // Prepare
        seed(appV1)
        val file = exportedFile(serviceV1)
        val expected = BackupInfo(NOW, MonetaDatabase.Schema.version, needsMigration = false)

        // Do
        val actual = serviceV1.prepareRestore(RestoreSource(file.absolutePath)).info

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN exported twice to same directory EXPECT second file name with suffix`() = runTest(dispatcher) {
        // Prepare
        seed(appV1)
        serviceV1.export(ExportTarget.Directory(out.absolutePath))
        val expected = "moneta-backup-2023-11-14-2213-2.sqlite"

        // Do
        val actual = serviceV1.export(ExportTarget.Directory(out.absolutePath)).fileName

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN backup with account goal restored EXPECT goal kept`() = runTest(dispatcher) {
        // Prepare
        seed(appV1)
        val accounts = appV1.koin.get<AccountRepository>()
        accounts.updatePlanning(accounts.observeAccounts().first().first().id, AccountGoal(900_000, LocalDate(2027, 5, 1)), null)
        val expected = accounts.observeAccounts().first()
        val file = exportedFile(serviceV1)
        mutate(appV1)

        // Do
        serviceV1.restore(serviceV1.prepareRestore(RestoreSource(file.absolutePath)))
        val actual = accounts.observeAccounts().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN older backup restored EXPECT data migrated to current schema`() = runTest(dispatcher) {
        // Prepare
        seed(appV1)
        val file = exportedFile(serviceV1)
        val expected = listOf<Any>(appV1.koin.get<AccountRepository>().observeAccounts().first(), listOf("migrated"))

        // Do
        val prepared = serviceV2.prepareRestore(RestoreSource(file.absolutePath))
        serviceV2.restore(prepared)
        val actual = listOf<Any>(
            appV2.koin.get<AccountRepository>().observeAccounts().first(),
            queryStrings(driverV2, "SELECT value FROM migration_probe"),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN older backup inspected EXPECT backup info requires migration`() = runTest(dispatcher) {
        // Prepare
        seed(appV1)
        val file = exportedFile(serviceV1)
        val expected = BackupInfo(NOW, MonetaDatabase.Schema.version, needsMigration = true)

        // Do
        val actual = serviceV2.prepareRestore(RestoreSource(file.absolutePath)).info

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN newer backup restored EXPECT newer version error`() = runTest(dispatcher) {
        // Prepare
        val file = exportedFile(serviceV2)
        val expected = BackupError.NewerVersion(
            backupVersion = MonetaDatabase.Schema.version + 1,
            supportedVersion = MonetaDatabase.Schema.version,
        )

        // Do
        val actual = assertFailsWith<BackupException> {
            serviceV1.prepareRestore(RestoreSource(file.absolutePath))
        }.error

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN non-sqlite file restored EXPECT not a backup error`() = runTest(dispatcher) {
        // Prepare
        val file = File(tmp, "notes.txt").apply { writeText("synthetic text, definitely not a database ".repeat(5)) }
        val expected = BackupError.NotABackup

        // Do
        val actual = assertFailsWith<BackupException> {
            serviceV1.prepareRestore(RestoreSource(file.absolutePath))
        }.error

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN foreign sqlite file restored EXPECT not a backup error`() = runTest(dispatcher) {
        // Prepare
        val file = File(tmp, "foreign.sqlite")
        rawDriver(file).use { it.execute(null, "CREATE TABLE notes (text TEXT NOT NULL)", 0) }
        val expected = BackupError.NotABackup

        // Do
        val actual = assertFailsWith<BackupException> {
            serviceV1.prepareRestore(RestoreSource(file.absolutePath))
        }.error

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN backup application id cleared EXPECT not a backup error`() = runTest(dispatcher) {
        // Prepare
        seed(appV1)
        val file = exportedFile(serviceV1)
        rawDriver(file).use { it.execute(null, "PRAGMA application_id = 0", 0) }
        val expected = BackupError.NotABackup

        // Do
        val actual = assertFailsWith<BackupException> {
            serviceV1.prepareRestore(RestoreSource(file.absolutePath))
        }.error

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN backup manifest removed EXPECT not a backup error`() = runTest(dispatcher) {
        // Prepare
        seed(appV1)
        val file = exportedFile(serviceV1)
        rawDriver(file).use { it.execute(null, "DROP TABLE backup_manifest", 0) }
        val expected = BackupError.NotABackup

        // Do
        val actual = assertFailsWith<BackupException> {
            serviceV1.prepareRestore(RestoreSource(file.absolutePath))
        }.error

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN backup has broken references EXPECT corrupted error`() = runTest(dispatcher) {
        // Prepare
        seed(appV1)
        val file = exportedFile(serviceV1)
        rawDriver(file).use { it.execute(null, "DELETE FROM account", 0) }
        val expected = BackupError.Corrupted

        // Do
        val actual = assertFailsWith<BackupException> {
            serviceV1.prepareRestore(RestoreSource(file.absolutePath))
        }.error

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN restore fails midway EXPECT rolled back error`() = runTest(dispatcher) {
        // Prepare
        seed(appV1)
        val file = exportedFile(serviceV1)
        val prepared = failingService.prepareRestore(RestoreSource(file.absolutePath))
        val expected = BackupError.RolledBack

        // Do
        val actual = assertFailsWith<BackupException> { failingService.restore(prepared) }.error

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN restore fails midway EXPECT live data unchanged`() = runTest(dispatcher) {
        // Prepare
        seed(appV1)
        val file = exportedFile(serviceV1)
        mutate(appV1)
        val expected = snapshot(appV1)
        val prepared = failingService.prepareRestore(RestoreSource(file.absolutePath))

        // Do
        assertFailsWith<BackupException> { failingService.restore(prepared) }
        val actual = snapshot(appV1)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN restore succeeds EXPECT safety copy restores previous data`() = runTest(dispatcher) {
        // Prepare
        seed(appV1)
        val file = exportedFile(serviceV1)
        mutate(appV1)
        val expected = snapshot(appV1)
        val restored = serviceV1.restore(serviceV1.prepareRestore(RestoreSource(file.absolutePath)))

        // Do
        serviceV1.restore(serviceV1.prepareRestore(RestoreSource(restored.safetyCopyPath)))
        val actual = snapshot(appV1)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN restore completes EXPECT live accounts flow emits restored data`() = runTest(dispatcher) {
        // Prepare
        seed(appV1)
        val expected = appV1.koin.get<AccountRepository>().observeAccounts().first()
        val file = exportedFile(serviceV1)
        mutate(appV1)
        val emissions = mutableListOf<List<Any>>()
        backgroundScope.launch {
            appV1.koin.get<AccountRepository>().observeAccounts().collect { emissions += it }
        }
        runCurrent()
        val prepared = serviceV1.prepareRestore(RestoreSource(file.absolutePath))

        // Do
        serviceV1.restore(prepared)
        runCurrent()
        val actual = emissions.last()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN backup has foreign android metadata table EXPECT restore succeeds with data as at export`() =
        runTest(dispatcher) {
            // Prepare
            seed(appV1)
            val expected = snapshot(appV1)
            val file = exportedFile(serviceV1)
            rawDriver(file).use {
                it.execute(null, "CREATE TABLE android_metadata (locale TEXT)", 0)
                it.execute(null, "INSERT INTO android_metadata VALUES ('xx_XX')", 0)
            }
            mutate(appV1)

            // Do
            serviceV1.restore(serviceV1.prepareRestore(RestoreSource(file.absolutePath)))
            val actual = snapshot(appV1)

            // Check
            assertEquals(expected, actual)
        }

    @Test
    fun `WHEN backup manifest has newer format version EXPECT unsupported format error`() = runTest(dispatcher) {
        // Prepare
        seed(appV1)
        val file = exportedFile(serviceV1)
        rawDriver(file).use {
            it.execute(null, "UPDATE backup_manifest SET value = '2' WHERE key = 'format_version'", 0)
        }
        val expected = BackupError.UnsupportedFormat(formatVersion = 2, supportedFormatVersion = 1)

        // Do
        val actual = assertFailsWith<BackupException> {
            serviceV1.prepareRestore(RestoreSource(file.absolutePath))
        }.error

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN truncated file with valid header restored EXPECT corrupted error`() = runTest(dispatcher) {
        // Prepare
        seed(appV1)
        val file = exportedFile(serviceV1)
        val truncated = File(tmp, "truncated.sqlite").apply { writeBytes(file.readBytes().copyOf(100)) }
        val expected = BackupError.Corrupted

        // Do
        val actual = assertFailsWith<BackupException> {
            serviceV1.prepareRestore(RestoreSource(truncated.absolutePath))
        }.error

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN migration of older backup fails EXPECT migration failed error`() = runTest(dispatcher) {
        // Prepare
        seed(appV1)
        val file = exportedFile(serviceV1)
        val expected = BackupError.MigrationFailed

        // Do
        val actual = assertFailsWith<BackupException> {
            failingMigrationService.prepareRestore(RestoreSource(file.absolutePath))
        }.error

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN migration of older backup fails EXPECT staging file removed`() = runTest(dispatcher) {
        // Prepare
        seed(appV1)
        val file = exportedFile(serviceV1)
        val expected = emptyList<String>()

        // Do
        assertFailsWith<BackupException> { failingMigrationService.prepareRestore(RestoreSource(file.absolutePath)) }
        val actual = File(tmp, "work4").list().orEmpty().filter { it.startsWith("restore-staging-") }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN backup restored EXPECT local state of live database unchanged`() = runTest(dispatcher) {
        // Prepare
        seed(appV1)
        val file = exportedFile(serviceV1)
        driverV1.execute(null, "UPDATE local_state SET value = 'synthetic-local-value'", 0)
        val expected = queryStrings(driverV1, "SELECT key || '=' || value FROM local_state")

        // Do
        serviceV1.restore(serviceV1.prepareRestore(RestoreSource(file.absolutePath)))
        val actual = queryStrings(driverV1, "SELECT key || '=' || value FROM local_state")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN backup has extra column EXPECT corrupted error`() = runTest(dispatcher) {
        // Prepare
        seed(appV1)
        val file = exportedFile(serviceV1)
        rawDriver(file).use { it.execute(null, "ALTER TABLE account ADD COLUMN extra TEXT", 0) }
        val expected = BackupError.Corrupted

        // Do
        val actual = assertFailsWith<BackupException> {
            serviceV1.prepareRestore(RestoreSource(file.absolutePath))
        }.error

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN prepared restore points outside work directory EXPECT io error`() = runTest(dispatcher) {
        // Prepare
        seed(appV1)
        val file = exportedFile(serviceV1)
        val outside = PreparedRestore(BackupInfo(NOW, MonetaDatabase.Schema.version, needsMigration = false), file.absolutePath)
        val expected = BackupError.Io

        // Do
        val actual = assertFailsWith<BackupException> { serviceV1.restore(outside) }.error

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN restore prepared EXPECT stale staging file removed`() = runTest(dispatcher) {
        // Prepare
        seed(appV1)
        val file = exportedFile(serviceV1)
        val stale = File(tmp, "work1/restore-staging-old.sqlite").apply { writeText("synthetic stale staging") }
        val expected = false

        // Do
        serviceV1.prepareRestore(RestoreSource(file.absolutePath))
        val actual = stale.exists()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN prepared restore discarded EXPECT staging file removed`() = runTest(dispatcher) {
        // Prepare
        seed(appV1)
        val file = exportedFile(serviceV1)
        val prepared = serviceV1.prepareRestore(RestoreSource(file.absolutePath))
        val expected = false

        // Do
        serviceV1.discard(prepared)
        val actual = File(prepared.stagingPath).exists()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing exported yet EXPECT no last export time`() = runTest(dispatcher) {
        // Prepare
        val expected: Instant? = null

        // Do
        val actual = serviceV1.lastExportAt()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN backup exported EXPECT last export time is export date`() = runTest(dispatcher) {
        // Prepare
        seed(appV1)
        serviceV1.export(ExportTarget.Directory(out.absolutePath))
        val expected: Instant? = NOW

        // Do
        val actual = serviceV1.lastExportAt()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN export fails EXPECT last export time unchanged`() = runTest(dispatcher) {
        // Prepare
        seed(appV1)
        val blocker = File(tmp, "blocker").apply { writeText("not a directory") }
        val expected: Instant? = null

        // Do
        runCatching { serviceV1.export(ExportTarget.Directory(blocker.absolutePath)) }
        val actual = serviceV1.lastExportAt()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN last export file holds garbage EXPECT no last export time`() = runTest(dispatcher) {
        // Prepare
        File(tmp, "work1").apply { mkdirs() }.resolve("last-export").writeText("not a number")
        val expected: Instant? = null

        // Do
        val actual = serviceV1.lastExportAt()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN last export time cannot be written EXPECT export still succeeds`() = runTest(dispatcher) {
        // Prepare
        seed(appV1)
        val real = DesktopBackupPlatform(File(tmp, "work5"), dispatcher)
        val unwritable = object : BackupPlatform by real {
            override fun writeText(path: String, text: String) = throw java.io.IOException("synthetic failure")
        }
        val service = BackupService(driverV1, unwritable, MonetaDatabase.Schema, clock, { TimeZone.UTC })
        val expected = "moneta-backup-2023-11-14-2213.sqlite"

        // Do
        val actual = service.export(ExportTarget.Directory(out.absolutePath)).fileName

        // Check
        assertEquals(expected, actual)
    }
}
