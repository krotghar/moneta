package app.moneta.connector.operations

import app.moneta.connector.connectorTools
import app.moneta.connector.reply
import app.moneta.connector.tool.Args
import app.moneta.connector.tool.ConnectorTool
import app.moneta.connector.tool.ToolContext
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.tag.TagId
import app.moneta.core.model.tag.TagInput
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

private val EXPENSE = arrayOf<Pair<String, Any?>>("kind" to "expense", "account" to "Карта", "amount" to "100")

class AiTagTest {
    private val family = TestFamily()

    @BeforeTest
    fun setUp() = runBlocking { family.setUp() }

    @AfterTest
    fun tearDown() = runBlocking { family.close() }

    private suspend fun tagOnPhone(name: String, archived: Boolean = false): TagId =
        family.onPhone { it.get<TagRepository>().create(TagInput(name, archived)) }

    /** Метки семьи и метки её операций. */
    private suspend fun tagging(): Pair<List<String>, List<Set<TagId>>> = family.tags() to family.operations().map(Operation::tagIds)

    @Test
    fun `WHEN operations are added EXPECT one tag on all of them`() = runBlocking {
        // Prepare
        val expected = listOf<Any>(listOf("ai"), 2, 1)

        // Do
        family.add(*EXPENSE)
        family.add("kind" to "transfer", "account" to "Карта", "to_account" to "Наличные", "amount" to "5")
        val (tags, sets) = tagging()
        val actual = listOf<Any>(tags, sets.count { it.size == 1 }, sets.flatten().distinct().size)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the tag is archived EXPECT it taken as it is`() = runBlocking {
        // Prepare
        val tag = tagOnPhone("ai", archived = true)
        val expected = listOf("ai") to listOf(setOf(tag))

        // Do
        family.add(*EXPENSE)
        val actual = tagging()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another device made the tag in another case EXPECT it reused`() = runBlocking {
        // Prepare
        family.add("kind" to "expense", "account" to "Карта", "amount" to "1", "date" to "2030-03-18")
        val tag = tagOnPhone("AI")
        val expected = listOf("AI") to listOf(setOf(tag))

        // Do
        family.add(*EXPENSE)
        val actual = tagging()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family has two such tags EXPECT the active one taken`() = runBlocking {
        // Prepare
        tagOnPhone("ai", archived = true)
        val active = tagOnPhone("Ai")
        val expected = listOf(setOf(active))

        // Do
        family.add(*EXPENSE)
        val actual = tagging().second

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two members add at once EXPECT one tag in the family`() = runBlocking(Dispatchers.Default) {
        // Prepare
        val add = connectorTools.single { it.definition.name == "add_operation" }
        val written = List(2) { CompletableDeferred<Unit>() }
        // Оба записали локально до того, как хоть один отправил.
        fun held(index: Int) = object : ConnectorTool by add {
            override suspend fun run(context: ToolContext, args: Args): JsonObject = add.run(context, args).also {
                written[index].complete(Unit)
                written.awaitAll()
            }
        }
        val args = JsonObject((EXPENSE.toList() + ("request_id" to "request-0001")).associate { it.first to json(it.second) })
        val expected = listOf<Any>(listOf(false, false), listOf("ai"), 2, 1)

        // Do
        val replies = listOf(family.alice, family.bob).mapIndexed { index, member ->
            async { family.harness.runner.call(member, held(index), args).reply() }
        }.awaitAll()
        val (tags, sets) = tagging()
        val actual = listOf<Any>(replies.map { it.isError }, tags, sets.size, sets.distinct().size)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the tag was deleted EXPECT a new one`() = runBlocking {
        // Prepare
        val id = family.expense()
        family.delete(id)
        family.onPhone { koin -> koin.get<TagRepository>().let { it.delete(it.observeTags().first().single().id) } }
        val expected = listOf("ai") to 1

        // Do
        family.add(*EXPENSE)
        val (tags, sets) = tagging()
        val actual = tags to sets.single().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the tag is also named in the call EXPECT no second one`() = runBlocking {
        // Prepare
        val expected = listOf<Any>(listOf("ai"), 1, emptyList<String>())

        // Do
        val reply = family.add(*EXPENSE, "tags" to listOf("ai", " AI "))
        val (tags, sets) = tagging()
        val actual = listOf<Any>(tags, sets.single().size, reply.strings("created"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the archived tag is also named in the call EXPECT it taken and no error`() = runBlocking {
        // Prepare
        val tag = tagOnPhone("ai", archived = true)
        val expected = listOf("ai") to listOf(setOf(tag))

        // Do
        family.add(*EXPENSE, "tags" to listOf("ai"))
        val actual = tagging()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a human operation is edited, deleted and restored EXPECT it untagged`() = runBlocking {
        // Prepare
        val id = family.addOnPhone(OperationDetails.Expense(family.card, 100, null, null))
        val expected = emptyList<String>() to listOf(emptySet<TagId>())

        // Do
        family.update(id, "amount" to "7")
        family.delete(id)
        family.restore(id)
        val actual = tagging()

        // Check
        assertEquals(expected, actual)
    }
}
