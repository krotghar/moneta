package app.moneta.core.database

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.native.NativeSqliteDriver
import co.touchlab.sqliter.DatabaseConfiguration
import co.touchlab.sqliter.JournalMode
import co.touchlab.sqliter.NO_VERSION_CHECK
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUUID
import platform.posix.getenv
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private const val INSERT_ACCOUNT = "INSERT INTO account (id, name, type, currency, in_budget, archived, start_balance, start_date, " +
    "created_at, updated_at, author_id) VALUES ('a1', 'Card', 'CARD', 'AMD', 1, 0, 0, 20260101, 1, 1, 'u1')"
private const val INSERT_OPERATION_OF_NO_ACCOUNT = "INSERT INTO operation (id, kind, date, outcome_account_id, outcome_amount, " +
    "created_at, updated_at, author_id) VALUES ('o1', 'EXPENSE', 20261130, 'nobody', 150000, 1, 1, 'u1')"
private const val COLUMNS = "SELECT m.name || '.' || c.name || ' ' || c.type || ' ' || c.\"notnull\" FROM sqlite_master m, " +
    "pragma_table_info(m.name) c WHERE m.type = 'table' ORDER BY 1"

@OptIn(ExperimentalForeignApi::class)
class IosDatabasePlatformTest {
    private val files = NSFileManager.defaultManager
    private val directory = NSTemporaryDirectory() + NSUUID().UUIDString
    private val opened = mutableListOf<SqlDriver>()

    private fun open(): SqlDriver = IosDatabasePlatform(directory).createDriver().also { opened += it }

    private fun SqlDriver.strings(sql: String): List<String?> = executeQuery(
        identifier = null,
        sql = sql,
        mapper = { cursor ->
            QueryResult.Value(buildList { while (cursor.next().value) add(cursor.getString(0)) })
        },
        parameters = 0,
    ).value

    /** The schema files keep no version; an application of that time would have written it. */
    private fun fillOld(directory: String, version: Long) {
        val driver = NativeSqliteDriver(
            DatabaseConfiguration(
                name = "moneta.db",
                version = NO_VERSION_CHECK,
                create = {},
                journalMode = JournalMode.DELETE,
                extendedConfig = DatabaseConfiguration.Extended(basePath = directory),
            ),
        )
        driver.execute(null, INSERT_ACCOUNT, 0)
        driver.execute(null, "PRAGMA user_version = $version", 0)
        driver.close()
    }

    @AfterTest
    fun tearDown() {
        opened.forEach { it.close() }
        files.removeItemAtPath(directory, error = null)
    }

    @Test
    fun `WHEN new database opened EXPECT it lies in the given directory`() {
        // Prepare
        val expected = true

        // Do
        open().strings("SELECT id FROM account")
        val actual = files.fileExistsAtPath("$directory/moneta.db")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN new database opened EXPECT its directory left out of backups`() {
        // Prepare
        val expected = true

        // Do
        open()
        val actual = NSURL.fileURLWithPath(directory).resourceValuesForKeys(listOf(NSURLIsExcludedFromBackupKey), error = null)
            ?.get(NSURLIsExcludedFromBackupKey)

        // Check
        assertEquals<Any?>(expected, actual)
    }

    @Test
    fun `WHEN database opened EXPECT write ahead log synced on every commit`() {
        // Prepare
        val expected = listOf<String?>("wal", "2")

        // Do
        val driver = open()
        val actual = driver.strings("PRAGMA journal_mode") + driver.strings("PRAGMA synchronous")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation of a missing account written EXPECT refused by the foreign key`() {
        // Prepare
        val driver = open()

        // Do
        val actual = assertFailsWith<Exception> { driver.execute(null, INSERT_OPERATION_OF_NO_ACCOUNT, 0) }

        // Check
        assertEquals(true, actual.message?.contains("FOREIGN KEY"), actual.message)
    }

    @Test
    fun `WHEN database opened again EXPECT the rows kept`() {
        // Prepare
        val first = open()
        first.execute(null, INSERT_ACCOUNT, 0)
        first.close()
        opened.clear()
        val expected = listOf<String?>("Card")

        // Do
        val actual = open().strings("SELECT name FROM account")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN databases of every old schema opened EXPECT each migrated with its rows`() {
        // Prepare
        val schemas = checkNotNull(getenv("MONETA_SCHEMAS")?.toKString()) { "MONETA_SCHEMAS is not set" }
        val current = newTestDriver().also { opened += it }.strings(COLUMNS).toSet()
        val oldVersions = 1L..<MonetaDatabase.Schema.version
        val expected = oldVersions.associateWith { Triple(listOf<String?>("${MonetaDatabase.Schema.version}"), listOf<String?>("Card"), current) }

        // Do
        val actual = oldVersions.associateWith { version ->
            val old = "$directory/$version"
            files.createDirectoryAtPath(old, withIntermediateDirectories = true, attributes = null, error = null)
            check(files.copyItemAtPath("$schemas/$version.db", toPath = "$old/moneta.db", error = null)) { "No schema $version" }
            fillOld(old, version)
            val driver = IosDatabasePlatform(old).createDriver().also { opened += it }
            Triple(driver.strings("PRAGMA user_version"), driver.strings("SELECT name FROM account"), driver.strings(COLUMNS).toSet())
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN database of a newer app opened EXPECT refused`() {
        // Prepare
        val first = open()
        first.execute(null, "PRAGMA user_version = ${MonetaDatabase.Schema.version + 1}", 0)
        first.close()
        opened.clear()

        // Do
        val actual = assertFailsWith<IllegalStateException> { open().strings("PRAGMA user_version") }

        // Check
        assertEquals(true, actual.message?.contains("newer"), actual.message)
    }
}
