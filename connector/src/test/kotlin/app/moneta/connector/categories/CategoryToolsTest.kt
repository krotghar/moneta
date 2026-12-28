package app.moneta.connector.categories

import app.moneta.connector.DELETED_BEFORE_NOTE
import app.moneta.connector.replica.Replicas
import app.moneta.connector.Harness
import app.moneta.connector.Reply
import app.moneta.connector.SAVED_BEFORE_NOTE
import app.moneta.connector.principal
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.sync.protocol.merge.EntityType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

private fun JsonObject.text(key: String): String? = get(key)?.jsonPrimitive?.content

class CategoryToolsTest {
    private val harness = Harness()
    private val backend = harness.backend
    private val alice = principal()

    @BeforeTest
    fun setUp() = runBlocking {
        harness.seed(alice) { koin ->
            val categories = koin.get<CategoryRepository>()
            val food = categories.create(CategoryInput(null, "Еда", CategoryKind.EXPENSE, false, null, null))
            categories.create(CategoryInput(food, "Кафе", CategoryKind.EXPENSE, false, null, null))
            categories.create(CategoryInput(null, "Транспорт", CategoryKind.EXPENSE, false, null, null))
            categories.create(CategoryInput(null, "Зарплата", CategoryKind.INCOME, false, null, null))
            categories.create(CategoryInput(null, "Старое", CategoryKind.EXPENSE, true, null, null))
        }
    }

    @AfterTest
    fun tearDown() = runBlocking { harness.replicas.close() }

    private suspend fun call(
        name: String,
        vararg args: Pair<String, String>,
        requestId: String = UUID.randomUUID().toString(),
        on: Harness = harness,
    ) = on.call(alice, categoryTools.single { it.definition.name == name }, *args, "request_id" to requestId)

    private fun names(): List<String> =
        backend.records(alice.familyId, EntityType.CATEGORY).map { it.fields.getValue("name").v.jsonPrimitive.content }.sorted()

    @Test
    fun `WHEN a subcategory is created EXPECT it under the parent with its kind`() = runBlocking {
        // Prepare
        val expected = listOf("true", "Доставка", "Еда", "expense")

        // Do
        val reply = call("create_category", "name" to " Доставка ", "parent" to "Еда")
        val actual = listOf("created", "name", "parent", "kind").map { reply.json.text(it) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the name is already taken EXPECT the existing category and no new one`() = runBlocking {
        // Prepare
        val before = names()
        val expected = listOf<Any?>("false", "Еда", before)

        // Do
        val reply = call("create_category", "name" to "еда", "allow_similar" to "true")
        val actual = listOf<Any?>(reply.json.text("created"), reply.json.text("name"), names())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the name is similar to existing ones EXPECT them offered and no new one`() = runBlocking {
        // Prepare
        val before = names()
        val expected = listOf<Any?>("false", listOf("Кафе"), before)

        // Do
        val reply = call("create_category", "name" to "Кафе")
        val similar = reply.json.getValue("similar").jsonArray.map { it.jsonObject.text("name") }
        val actual = listOf<Any?>(reply.json.text("created"), similar, names())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a similar name is allowed EXPECT the category created`() = runBlocking {
        // Prepare
        val expected = "true"

        // Do
        val actual = call("create_category", "name" to "Еда вне дома", "allow_similar" to "true").json.text("created")

        // Check
        assertEquals(expected, actual)
    }

    private suspend fun idOf(name: String): String {
        val records = backend.records(alice.familyId, EntityType.CATEGORY)
        return records.single { it.fields.getValue("name").v.jsonPrimitive.content == name }.id
    }

    @Test
    fun `WHEN a category breaks a rule EXPECT its refusal and nothing changed`() = runBlocking {
        // Prepare
        val before = names()
        val archived = idOf("Старое")
        val calls: List<Pair<String, suspend () -> Reply>> = listOf(
            "Имя категории — не длиннее 100 символов" to { call("create_category", "name" to "x".repeat(101)) },
            "«Кафе» — уже подкатегория: уровней только два" to { call("create_category", "name" to "Новая", "parent" to "Кафе") },
            "Вид подкатегории должен совпадать с видом «Зарплата» (income)" to
                { call("create_category", "name" to "Новая", "parent" to "Зарплата", "kind" to "expense") },
            "Нет категории «Нет такой». Есть: «Еда», «Зарплата», «Еда / Кафе», «Транспорт»" to
                { call("create_category", "name" to "Новая", "parent" to "Нет такой") },
            "Категория «Старое» в архиве" to { call("create_category", "name" to "Новая", "parent" to archived) },
            "Категория «еда» уже есть на этом уровне" to { call("rename_category", "category" to "Транспорт", "name" to "еда") },
            "Имя категории не должно быть пустым" to { call("rename_category", "category" to "Транспорт", "name" to "\u200B") },
        )
        val expected = calls.map { Reply(it.first, true) } to before

        // Do
        val actual = calls.map { it.second() } to names()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the parent or the renamed one is named in part EXPECT refusal with the match offered`() = runBlocking {
        // Prepare
        val before = names()
        val refusal = Reply(
            "Ничего не записано: точного имени «Транс» нет. Подходит: «Транспорт» (${idOf("Транспорт")})",
            true,
        )
        val expected = listOf<Any>(refusal, refusal, before)

        // Do
        val created = call("create_category", "name" to "Новая", "parent" to "Транс")
        val renamed = call("rename_category", "category" to "Транс", "name" to "Дорога")
        val actual = listOf<Any>(created, renamed, names())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the parent is of both kinds and no kind is given EXPECT an expense subcategory`() = runBlocking {
        // Prepare
        harness.seed(alice) {
            it.get<CategoryRepository>().create(CategoryInput(null, "Прочее", CategoryKind.BOTH, false, null, null))
        }
        val expected = "expense"

        // Do
        val actual = call("create_category", "name" to "Мелочи", "parent" to "Прочее").json.text("kind")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a category is renamed EXPECT only the name changed`() = runBlocking {
        // Prepare
        val stored = backend.records(alice.familyId, EntityType.CATEGORY)
            .single { it.fields.getValue("name").v.jsonPrimitive.content == "Кафе" }
        val expected = listOf<Any?>(
            "Кофейни", "Еда", stored.fields.getValue("parentId"), stored.fields.getValue("kind"),
        )

        // Do
        val reply = call("rename_category", "category" to "Кафе", "name" to "Кофейни")
        val renamed = backend.records(alice.familyId, EntityType.CATEGORY).single { it.id == stored.id }
        val actual = listOf<Any?>(
            renamed.fields.getValue("name").v.jsonPrimitive.content, reply.json.text("parent"),
            renamed.fields.getValue("parentId"), renamed.fields.getValue("kind"),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the answer to a creation is lost and the server restarts EXPECT the repeat to find its own category`() = runBlocking {
        // Prepare
        backend.afterPush = { error("lost") }
        call("create_category", "name" to "Подарки", requestId = "request-0001")
        backend.afterPush = {}
        val restarted = Harness(harness.clock, backend)
        val expected = listOf<Any?>("true", "true", "Подарки", 1)

        // Do
        val reply = call("create_category", "name" to "Подарки", requestId = "request-0001", on = restarted)
        restarted.replicas.close()
        val actual = listOf<Any?>(
            reply.json.text("created"), reply.json.text("repeated"), reply.json.text("name"), names().count { it == "Подарки" },
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the created category is deleted before the repeat EXPECT it not created again`() = runBlocking {
        // Prepare
        call("create_category", "name" to "Подарки", requestId = "request-0001")
        harness.seed(alice) { koin ->
            val categories = koin.get<CategoryRepository>()
            categories.delete(categories.observeCategories().first().single { it.name == "Подарки" }.id)
        }
        val restarted = Harness(harness.clock, backend)
        val expected = "true" to listOf(DELETED_BEFORE_NOTE)

        // Do
        val reply = call("create_category", "name" to "Подарки", requestId = "request-0001", on = restarted)
        restarted.replicas.close()
        val actual = reply.json.text("deleted") to reply.json["notes"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another category comes with a used request after a restart EXPECT the old one and a word that nothing is created`() = runBlocking {
        // Prepare
        call("create_category", "name" to "Подарки", requestId = "request-0001")
        val restarted = Harness(harness.clock, backend)
        val expected = listOf("Подарки", listOf(SAVED_BEFORE_NOTE), 0)

        // Do
        val reply = call("create_category", "name" to "Садоводство", requestId = "request-0001", on = restarted)
        restarted.replicas.close()
        val notes = reply.json["notes"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
        val actual = listOf(reply.json.text("name"), notes, names().count { it == "Садоводство" })

        // Check
        assertEquals<List<Any?>>(expected, actual)
    }

    @Test
    fun `WHEN the created category is deleted but in use before the repeat EXPECT it as it is`() = runBlocking {
        // Prepare
        call("create_category", "name" to "Подарки", requestId = "request-0001")
        val late = principal(alice.familyId)
        val phones = Replicas(harness.backend, harness.clock)
        phones.use(late) { phone ->
            phone.refresh()
            val categories = phone.koin.get<CategoryRepository>()
            val gifts = categories.observeCategories().first().single { it.name == "Подарки" }.id
            harness.seed(alice) { it.get<CategoryRepository>().delete(gifts) }
            categories.create(CategoryInput(gifts, "Дни рождения", CategoryKind.EXPENSE, false, null, null))
            phone.send()
        }
        phones.close()
        val restarted = Harness(harness.clock, backend)
        val expected = listOf<Any?>("true", "Подарки", null)

        // Do
        val reply = call("create_category", "name" to "Подарки", requestId = "request-0001", on = restarted)
        restarted.replicas.close()
        val actual = listOf<Any?>(reply.json.text("created"), reply.json.text("name"), reply.json.text("deleted"))

        // Check
        assertEquals(expected, actual)
    }
}
