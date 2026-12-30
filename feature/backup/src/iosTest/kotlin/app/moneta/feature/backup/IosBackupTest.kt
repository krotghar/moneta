package app.moneta.feature.backup

import app.cash.sqldelight.db.AfterVersion
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlSchema
import app.moneta.core.database.IosDatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.feature.backup.internal.queryStrings
import app.moneta.feature.backup.model.BackupError
import app.moneta.feature.backup.model.BackupException
import app.moneta.feature.backup.model.ExportTarget
import app.moneta.feature.backup.model.RestoreSource
import app.moneta.feature.backup.platform.IosBackupPlatform
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.TimeZone
import org.koin.dsl.koinApplication
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val now = Instant.fromEpochMilliseconds(1_700_000_000_000)
private fun category(name: String) = CategoryInput(null, name, CategoryKind.EXPENSE, false, null, null)

/** The database of the next version of the app. */
private val nextSchema = object : SqlSchema<QueryResult.Value<Unit>> {
    override val version: Long = MonetaDatabase.Schema.version + 1

    override fun create(driver: SqlDriver): QueryResult.Value<Unit> {
        MonetaDatabase.Schema.create(driver)
        driver.execute(null, "CREATE TABLE migration_probe (value TEXT NOT NULL)", 0)
        return QueryResult.Unit
    }

    override fun migrate(driver: SqlDriver, oldVersion: Long, newVersion: Long, vararg callbacks: AfterVersion): QueryResult.Value<Unit> {
        driver.execute(null, "CREATE TABLE migration_probe (value TEXT NOT NULL)", 0)
        driver.execute(null, "INSERT INTO migration_probe VALUES ('migrated')", 0)
        return QueryResult.Unit
    }
}

/** The backup over real files and the database of the app, as the phone has them. */
@OptIn(ExperimentalForeignApi::class)
class IosBackupTest {
    private val directory = NSTemporaryDirectory().trimEnd('/') + "/backup-test-${Uuid.random()}"
    private val chosen = "$directory/chosen"
    private val application = koinApplication { modules(databaseModule(IosDatabasePlatform("$directory/db"))) }
    private val driver = application.koin.get<SqlDriver>()
    private val categories = application.koin.get<CategoryRepository>()
    private val platform = IosBackupPlatform("$directory/work")
    private val service = BackupService(driver, platform, MonetaDatabase.Schema, object : Clock { override fun now() = now }, { TimeZone.UTC })

    @AfterTest
    fun tearDown() {
        application.close()
        NSFileManager.defaultManager.removeItemAtPath(directory, error = null)
    }

    private fun names(): List<String> = runBlocking { categories.observeCategories(includeArchived = true).first().filterNot { it.isSystem }.map { it.name }.sorted() }

    private fun chooseDirectory() = platform.writeText("$chosen/.keep", "")

    @Test
    fun `WHEN copy restored EXPECT the data as it was when copied`() = runBlocking {
        // Prepare
        chooseDirectory()
        categories.create(category("Еда"))
        val exported = service.export(ExportTarget.Directory(chosen))
        categories.create(category("Лишняя"))
        val expected = listOf("Еда", "Лишняя") to listOf("Еда")
        val before = names()

        // Do
        service.restore(service.prepareRestore(RestoreSource("$chosen/${exported.fileName}")))
        val actual = before to names()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN copied twice in a minute EXPECT two whole files and nothing beside them`() = runBlocking {
        // Prepare
        chooseDirectory()
        categories.create(category("Еда"))
        val expected = listOf(".keep", "moneta-backup-2023-11-14-2213-2.sqlite", "moneta-backup-2023-11-14-2213.sqlite")

        // Do
        repeat(2) { service.export(ExportTarget.Directory(chosen)) }
        val actual = platform.listFileNames(chosen).sorted()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN copied EXPECT its time kept and no whole copy left in the app`() = runBlocking {
        // Prepare
        chooseDirectory()
        val expected = Triple(null, now, listOf("last-export"))
        val before = service.lastExportAt()

        // Do
        service.export(ExportTarget.Directory(chosen))
        val actual = Triple(before, service.lastExportAt(), platform.listFileNames(platform.workDirectory))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN place cannot be written EXPECT an error and no time of a copy`() = runBlocking {
        // Prepare
        val expected = BackupError.Io to null

        // Do
        val error = assertFailsWith<BackupException> { service.export(ExportTarget.Directory("$directory/none")) }
        val actual = error.error to service.lastExportAt()

        // Check
        assertEquals<Any>(expected, actual)
    }

    @Test
    fun `WHEN another file chosen EXPECT it refused and the data kept`() = runBlocking {
        // Prepare
        categories.create(category("Еда"))
        platform.writeText("$chosen/note.sqlite", "not a database at all, only a long enough text to read a header of one hundred bytes from it, and more")
        val expected = BackupError.NotABackup to listOf("Еда")

        // Do
        val error = assertFailsWith<BackupException> { service.prepareRestore(RestoreSource("$chosen/note.sqlite")) }
        val actual = error.error to names()

        // Check
        assertEquals<Any>(expected, actual)
    }

    @Test
    fun `WHEN copy of an older app restored EXPECT it brought to the current version`() = runBlocking {
        // Prepare
        chooseDirectory()
        categories.create(category("Еда"))
        val exported = service.export(ExportTarget.Directory(chosen))
        val next = platform.createDatabase("$directory/next.sqlite", nextSchema)
        val nextService = BackupService(next, IosBackupPlatform("$directory/next-work"), nextSchema, object : Clock { override fun now() = now }, { TimeZone.UTC })
        val expected = listOf("Еда") to listOf("migrated")

        // Do
        nextService.restore(nextService.prepareRestore(RestoreSource("$chosen/${exported.fileName}")))
        val actual = queryStrings(next, "SELECT name FROM category WHERE is_system = 0") to queryStrings(next, "SELECT value FROM migration_probe")
        next.close()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN restored EXPECT the data before it kept as a safety copy`() = runBlocking {
        // Prepare
        chooseDirectory()
        val exported = service.export(ExportTarget.Directory(chosen))
        categories.create(category("Поздняя"))
        val expected = listOf("Поздняя")

        // Do
        val result = service.restore(service.prepareRestore(RestoreSource("$chosen/${exported.fileName}")))
        val copy = platform.openDatabase(result.safetyCopyPath)
        val actual = queryStrings(copy, "SELECT name FROM category WHERE is_system = 0")
        copy.close()

        // Check
        assertEquals(expected, actual)
    }
}
