package app.moneta.core.database

import app.moneta.core.database.internal.RecordWriter
import app.moneta.core.database.repository.SqlTagRepository
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.ExternalSource
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.tag.Tag
import app.moneta.core.model.tag.TagId
import app.moneta.core.model.tag.TagInput
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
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
    private val driver = newTestDriver()
    private val database = MonetaDatabase(driver)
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

    private fun everything(): List<Any> =
        database.syncQueries.allTags().executeAsList() + database.changeLogQueries.selectAll().executeAsList()

    @Test
    fun `WHEN deleted tag restored EXPECT it observed with same id, meta and import key and the change logged`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(trip, tripRef)
        val expected = repository.observeTags().first() to listOf("CREATE", "DELETE", "UPDATE")
        repository.delete(id)

        // Do
        repository.restore(id)
        val actual = repository.observeTags().first() to database.changeLogQueries.selectAll().executeAsList().map { it.change_type }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tag restored twice EXPECT the second time writes nothing`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(trip)
        repository.delete(id)
        repository.restore(id)
        val expected = everything()

        // Do
        repository.restore(id)
        val actual = everything()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN unknown tag restored EXPECT NotFound`() = runTest(dispatcher) {
        // Do / Check
        assertFailsWith<DomainException.NotFound> { repository.restore(TagId(tagUuid)) }
    }

    @Test
    fun `WHEN tag restored after a new one took its name EXPECT NameTaken and nothing written`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(trip, tripRef)
        repository.delete(id)
        repository.create(TagInput("поездка", archived = true))
        val expected = "Поездка" to everything()

        // Do
        val error = assertFailsWith<DomainException.NameTaken> { repository.restore(id) }
        val actual = error.name to everything()

        // Check
        assertEquals(expected, actual)
    }
}
