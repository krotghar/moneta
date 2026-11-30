package app.moneytracker.core.database

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.database.internal.RecordWriter
import app.moneytracker.core.database.repository.SqlTagRepository
import app.moneytracker.core.model.common.AuthorId
import app.moneytracker.core.model.common.ExternalRef
import app.moneytracker.core.model.common.ExternalSource
import app.moneytracker.core.model.common.RecordMeta
import app.moneytracker.core.model.tag.Tag
import app.moneytracker.core.model.tag.TagId
import app.moneytracker.core.model.tag.TagInput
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
private val tagUuid = Uuid.parse("00000000-0000-0000-0000-000000000051")

private val tripRef = ExternalRef(ExternalSource.ZENMONEY, "zm-tag-1")
private val tagUuid2 = Uuid.parse("00000000-0000-0000-0000-000000000052")
private val tagUuid3 = Uuid.parse("00000000-0000-0000-0000-000000000053")
private val trip = TagInput("Поездка", archived = false)
private val archivedTrip = TagInput("Поездка", archived = true)

class TagRepositoryTest {
    private val ids = ArrayDeque(listOf(tagUuid, tagUuid2, tagUuid3))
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
    private val repository = SqlTagRepository(database, writer, { ids.removeFirst() }, dispatcher)

    @AfterTest
    fun tearDown() {
        driver.close()
    }

    @Test
    fun `WHEN tag created EXPECT it is observed with meta`() = runTest(dispatcher) {
        // Prepare
        val expected = listOf(Tag(TagId(tagUuid), "Поездка", false, null, RecordMeta(NOW, NOW, null, authorId)))

        // Do
        repository.create(trip)
        val actual = repository.observeTags().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tag archived EXPECT it is hidden from non-archived list`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(trip)
        val expected = emptyList<Tag>()

        // Do
        repository.update(id, archivedTrip)
        val actual = repository.observeTags(includeArchived = false).first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tag searched by name in different case EXPECT found`() = runTest(dispatcher) {
        // Prepare
        val expected = TagId(tagUuid)
        repository.create(trip)

        // Do
        val actual = repository.findByName("ПОЕЗДКА")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tag deleted EXPECT findByExternalRef still returns it with deletedAt`() = runTest(dispatcher) {
        // Prepare
        val expected = NOW
        val id = repository.create(trip, tripRef)

        // Do
        repository.delete(id)
        val actual = repository.findByExternalRef(tripRef)?.meta?.deletedAt

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tags observed EXPECT names ordered case-insensitively`() = runTest(dispatcher) {
        // Prepare
        val expected = listOf("арбуз", "Борщ", "вода")
        repository.create(TagInput("вода", false))
        repository.create(TagInput("Борщ", false))
        repository.create(TagInput("арбуз", false))

        // Do
        val actual = repository.observeTags().first().map { it.name }

        // Check
        assertEquals(expected, actual)
    }
}
