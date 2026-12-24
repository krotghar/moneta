package app.moneta.connector.operations

import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.payeeId
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.tag.TagInput
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val EXPENSE = arrayOf<Pair<String, Any?>>("kind" to "expense", "account" to "Карта", "amount" to "100")
private val DEBT = arrayOf<Pair<String, Any?>>("kind" to "debt", "account" to "Карта", "amount" to "100", "debt_direction" to "given")

class PayeeAndTagsTest {
    private val family = TestFamily()

    @BeforeTest
    fun setUp() = runBlocking { family.setUp() }

    @AfterTest
    fun tearDown() = runBlocking { family.close() }

    private suspend fun tagOnPhone(name: String, archived: Boolean = false) =
        family.onPhone { it.get<TagRepository>().create(TagInput(name, archived)) }

    @Test
    fun `WHEN the payee has the same name in another spelling EXPECT the existing one`() = runBlocking {
        // Prepare
        val payee = family.addPayee("Мёд и хлеб")
        val expected = listOf(payee) to listOf("Мёд и хлеб")

        // Do
        family.add(*EXPENSE, "payee" to "мед  и ХЛЕБ")
        val actual = family.operations().map { it.details.payeeId() } to family.payees()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only a similar payee exists EXPECT its id and the flag offered`() = runBlocking {
        // Prepare
        val taxi = family.addPayee("Яндекс Такси")
        val expected = "Получателя «Яндекс» нет. Похожие: «Яндекс Такси» (${taxi.value}). " +
            "Передай id подходящего или new_payee=true, чтобы завести нового" to family.serverState()

        // Do
        val actual = family.add(*EXPENSE, "payee" to "Яндекс").text to family.serverState()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new payee is allowed despite a similar one EXPECT it created`() = runBlocking {
        // Prepare
        family.addPayee("Яндекс Такси")
        val expected = listOf("получатель «Яндекс»") to listOf("Яндекс", "Яндекс Такси")

        // Do
        val reply = family.add(*EXPENSE, "payee" to "Яндекс", "new_payee" to true)
        val actual = reply.strings("created") to family.payees()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new payee is allowed but the name matches in full EXPECT the existing one`() = runBlocking {
        // Prepare
        val payee = family.addPayee("Яндекс")
        family.addPayee("Яндекс Такси")
        val expected = listOf(payee) to listOf("Яндекс", "Яндекс Такси")

        // Do
        family.add(*EXPENSE, "payee" to "яндекс", "new_payee" to true)
        val actual = family.operations().map { it.details.payeeId() } to family.payees()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two payees share the name EXPECT both ids even with the flag`() = runBlocking {
        // Prepare
        val ids = listOf(family.addPayee("Аптека"), family.addPayee("Аптека")).map { it.value.toString() }
        val expected = listOf(true, true, true)

        // Do
        val reply = family.add(*EXPENSE, "payee" to "Аптека", "new_payee" to true)
        val actual = listOf(reply.isError) + ids.map { it in reply.text }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the payee is an unknown id EXPECT an error and not a payee named so`() = runBlocking {
        // Prepare
        val expected = listOf<Any>(true, emptyList<String>())

        // Do
        val reply = family.add(*EXPENSE, "payee" to Uuid.random(), "new_payee" to true)
        val actual = listOf<Any>(reply.isError, family.payees())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the person of a debt is not known EXPECT the people offered and nothing created`() = runBlocking {
        // Prepare
        val friend = family.addPayee("Арам")
        family.addPayee("Магазин")
        family.addOnPhone(OperationDetails.Debt(family.card, 100, DebtDirection.GIVEN, friend))
        val expected = "Получателя «Сергей» нет. Есть: «Арам» (${friend.value}). " +
            "Передай id подходящего или new_payee=true, чтобы завести нового" to family.serverState()

        // Do
        val actual = family.add(*DEBT, "payee" to "Сергей").text to family.serverState()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new person of a debt is allowed EXPECT the debt saved with them`() = runBlocking {
        // Prepare
        val expected = listOf("Сергей") to 1

        // Do
        family.add(*DEBT, "payee" to "Сергей", "new_payee" to true)
        val actual = family.payees() to family.operationRecords()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tags are given EXPECT the known one reused and the new one created`() = runBlocking {
        // Prepare
        val trip = tagOnPhone("Поездка")
        val expected = listOf<Any>(listOf("ai", "дом", "Поездка"), listOf("метка «дом»"), true)

        // Do
        val reply = family.add(*EXPENSE, "tags" to listOf("поездка", "дом", "Дом"))
        val saved = family.operations().single().tagIds
        val actual = listOf<Any>(family.tags().sortedBy { it.lowercase() }, reply.strings("created"), trip in saved && saved.size == 3)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only a similar tag exists EXPECT a new one only with the flag`() = runBlocking {
        // Prepare
        tagOnPhone("поездка в горы")
        val expected = listOf(true, false) to listOf("ai", "поездка", "поездка в горы")

        // Do
        val refused = family.add(*EXPENSE, "tags" to listOf("поездка"))
        val allowed = family.add(*EXPENSE, "tags" to listOf("поездка"), "new_tags" to true)
        val actual = listOf(refused.isError, allowed.isError) to family.tags()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the tag is archived EXPECT an error even with the flag`() = runBlocking {
        // Prepare
        tagOnPhone("ремонт", archived = true)
        val expected = "Метка «ремонт» в архиве" to family.serverState()

        // Do
        val actual = family.add(*EXPENSE, "tags" to listOf("ремонт"), "new_tags" to true).text to family.serverState()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a flag has nothing to apply to EXPECT an error`() = runBlocking {
        // Prepare
        val expected = listOf(
            "Флаг new_payee не к чему применить: не передан payee", "Флаг new_tags не к чему применить: не переданы tags",
        )

        // Do
        val actual = listOf(family.add(*EXPENSE, "new_payee" to true), family.add(*EXPENSE, "new_tags" to true)).map { it.text }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a text cannot be stored EXPECT the parameter named and nothing sent`() = runBlocking {
        // Prepare
        val expected = listOf(
            "Параметр «comment» содержит недопустимые символы", "Параметр «payee» содержит недопустимые символы",
            "Параметр «tags» содержит недопустимые символы", "Параметр «comment» слишком длинный", "Параметр «payee» слишком длинный",
        ) to family.serverState()

        // Do
        val replies = listOf(
            family.add(*EXPENSE, "comment" to "a\u0000b"),
            family.add(*EXPENSE, "payee" to "a\uD83Db"),
            family.add(*EXPENSE, "tags" to listOf("a\u0007")),
            family.add(*EXPENSE, "comment" to "a".repeat(1_001)),
            family.add(*EXPENSE, "payee" to "a".repeat(101)),
        )
        val actual = replies.map { it.text } to family.serverState()

        // Check
        assertEquals(expected, actual)
    }
}
