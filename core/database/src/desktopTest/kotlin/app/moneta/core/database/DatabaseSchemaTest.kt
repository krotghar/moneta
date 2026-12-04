package app.moneta.core.database

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.internal.RecordWriter
import app.moneta.core.database.repository.SqlCategoryRepository
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val NOW = Instant.fromEpochMilliseconds(1_700_000_000_000)
private val authorId = AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa"))
private val systemAuthorId = AuthorId(Uuid.parse("00000000-0000-0000-0000-000000000000"))

class DatabaseSchemaTest {
    private val driver = JdbcSqliteDriver(
        JdbcSqliteDriver.IN_MEMORY,
        Properties().apply { put("foreign_keys", "true") },
        MonetaDatabase.Schema,
    )
    private val database = MonetaDatabase(driver)
    private val dispatcher = StandardTestDispatcher()
    private val clock = object : Clock {
        override fun now() = NOW
    }
    private val writer = RecordWriter(database, clock, { authorId }, dispatcher)
    private val categories = SqlCategoryRepository(database, writer, { Uuid.random() }, dispatcher)

    @AfterTest
    fun tearDown() {
        driver.close()
    }

    @Test
    fun `WHEN schema created EXPECT user_version equals schema version 7`() {
        // Prepare
        val expected = 7L

        // Do
        val actual = driver.executeQuery(
            identifier = null,
            sql = "PRAGMA user_version",
            mapper = { cursor ->
                cursor.next()
                QueryResult.Value(cursor.getLong(0))
            },
            parameters = 0,
        ).value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN schema created EXPECT system uncategorized category present`() = runTest(dispatcher) {
        // Prepare
        val epoch = Instant.fromEpochMilliseconds(0)
        val expected = listOf(
            Category(
                id = CategoryId.UNCATEGORIZED,
                parentId = null,
                name = "Uncategorized",
                kind = CategoryKind.EXPENSE,
                archived = false,
                isSystem = true,
                color = null,
                icon = null,
                externalRef = null,
                meta = RecordMeta(epoch, epoch, null, systemAuthorId),
            ),
        )

        // Do
        val actual = categories.observeCategories().first()

        // Check
        assertEquals(expected, actual)
    }
}
