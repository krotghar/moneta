package app.moneta.sync.client

import app.cash.sqldelight.db.SqlDriver
import app.moneta.core.model.tag.TagInput
import app.moneta.sync.client.engine.DatabaseCompaction
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** `VACUUM` over the driver of the platform, whose reads and writes may go through different connections. */
class DatabaseCompactionTest {
    private val client = TestClient("compaction", 1_900_000_000_000L)
    private val driver = client.get<SqlDriver>()

    @AfterTest
    fun tearDown() = client.close()

    @Test
    fun `WHEN most of the file is free EXPECT it compacted once and the rows kept`() = runTest {
        // Prepare
        val tag = client.tags.create(TagInput("Отпуск", false))
        client.database.transaction {
            repeat(2_000) { client.database.syncQueries.upsertLocalValue("filler.$it", "x".repeat(500)) }
        }
        driver.execute(null, "DELETE FROM local_state WHERE key LIKE 'filler.%'", 0)
        val compaction = DatabaseCompaction(driver, minFreeBytes = 1)
        val expected = Triple(true, false, "Отпуск")

        // Do
        val first = compaction.compactIfNeeded()
        val second = compaction.compactIfNeeded()
        val actual = Triple(first, second, client.database.tagQueries.selectById(tag.value.toString()).executeAsOne().name)

        // Check
        assertEquals(expected, actual)
    }
}
