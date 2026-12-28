package app.moneta.connector.operations

import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.OneTimePlan
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.RecurringPlan
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private fun postedAgain(id: String, date: LocalDate) =
    "Операция не возвращена. Этот платёж уже провели заново: операция $id, $date, 100.00 AMD. Возврат создал бы дубль"

private fun waitsAgain(rule: String) = "Она проведена из запланированной операции $rule: та снова ждёт «Провести» на 2030-03-18. " +
    "Если платёж не нужен совсем, удали и её: delete_operation с этим id"

private fun stillWaits(rule: String, date: String) =
    "Этот же платёж ещё ждёт «Провести» на $date: если он уже не нужен, удали операцию $rule"

class DeleteRestoreTest {
    private val family = TestFamily()

    @BeforeTest
    fun setUp() = runBlocking { family.setUp() }

    @AfterTest
    fun tearDown() = runBlocking { family.close() }

    /** Даты, на которые телефон ждёт «Провести». */
    private suspend fun awaited(through: LocalDate = TOMORROW): List<LocalDate> = family.onPhone { koin ->
        val recurring = koin.get<RecurringOperationRepository>()
        RecurringPlan.expected(recurring.observeRecurringOperations().first(), recurring.observeHandled().first(), through).map { it.date }
    }

    private suspend fun post(rule: RecurringOperationId, occurrence: LocalDate, date: LocalDate = TODAY): String =
        family.onPhone { koin ->
            val details = OperationDetails.Expense(family.card, 10_000, null, null)
            koin.get<RecurringOperationRepository>().post(rule, occurrence, OperationInput(date, details, null, emptySet()))
        }.value.toString()

    private suspend fun restoreOnce(id: String) = family.call("restore_operation", "id" to id, "request_id" to "restore-once")

    private suspend fun live(): List<String> = family.operations().map { it.id.value.toString() }

    @Test
    fun `WHEN an operation is deleted and restored EXPECT the envelope after each step`() = runBlocking {
        // Prepare
        family.expense("category" to "Такси", "amount" to "50")
        val id = family.expense("category" to "Такси")
        val before = family.operation(id)?.let { OperationInput(it.date, it.details, it.comment, it.tagIds) }
        val expected = listOf<Any?>("deleted", "Такси", "-50.00 AMD", "done", "Такси", "-150.00 AMD", before)

        // Do
        val deleted = family.delete(id)
        val restored = family.restore(id)
        val after = family.operation(id)?.let { OperationInput(it.date, it.details, it.comment, it.tagIds) }
        val actual = listOf(deleted, restored).flatMap { listOf(it.text("status"), it.budget("envelope"), it.budget("available")) } + after

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the last operation of an envelope is deleted EXPECT the envelope at zero`() = runBlocking {
        // Prepare
        val id = family.expense("category" to "Такси")
        val expected = "Такси" to "0.00 AMD"

        // Do
        val reply = family.delete(id)
        val actual = reply.budget("envelope") to reply.budget("available")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the state is already as asked EXPECT a note and nothing sent`() = runBlocking {
        // Prepare
        val alive = family.expense()
        val planned = family.expense("date" to "2030-03-18")
        val deleted = family.expense()
        family.delete(deleted)
        val expected = listOf("Операция не удалена", "Операция не удалена", "Уже удалена") to family.serverState()

        // Do
        val replies = listOf(family.restore(alive), family.restore(planned), family.delete(deleted))
        val actual = replies.map { it.notes().single() } to family.serverState()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a planned operation is deleted and restored EXPECT the phone to stop and start waiting`() = runBlocking {
        // Prepare
        val id = family.expense("date" to "2030-03-18")
        val expected = listOf("deleted" to emptyList(), "planned" to listOf(TOMORROW))

        // Do
        val actual = listOf(suspend { family.delete(id) }, { family.restore(id) }).map { it().text("status") to awaited() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a planned operation is skipped in the app EXPECT restore to bring it back`() = runBlocking {
        // Prepare
        val id = family.expense("date" to "2030-03-18")
        family.onPhone { it.get<RecurringOperationRepository>().skip(RecurringOperationId(Uuid.parse(id)), TOMORROW) }
        val expected = "planned" to listOf(TOMORROW)

        // Do
        val actual = family.restore(id).text("status") to awaited()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an operation moved to the future is restored EXPECT it not doubled`() = runBlocking {
        // Prepare
        val id = family.expense()
        family.update(id, "date" to "2030-03-18")
        val expected = listOf<Any?>("planned", emptyList<String>(), 1)

        // Do
        val reply = family.restore(id)
        val actual = listOf<Any?>(reply.text("status"), live(), family.rules().size)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the planned operation is already posted EXPECT the id of the posted one`() = runBlocking {
        // Prepare
        val rule = family.expense("date" to "2030-03-18")
        val posted = post(RecurringOperationId(Uuid.parse(rule)), TOMORROW)
        val expected = listOf("Уже проведена: удаляй операцию $posted", "Запланированная операция уже проведена: её id — $posted")

        // Do
        val actual = listOf(family.delete(rule).text, family.restore(rule).text)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a posted operation is deleted EXPECT the payment to wait again until it is restored`() = runBlocking {
        // Prepare
        val rule = family.expense("date" to "2030-03-18")
        val posted = post(RecurringOperationId(Uuid.parse(rule)), TOMORROW)
        val expected = listOf(listOf(waitsAgain(rule)) to listOf(TOMORROW), emptyList<String>() to emptyList())

        // Do
        val actual = listOf(suspend { family.delete(posted) }, { family.restore(posted) }).map { step ->
            val notes = step().notes().filterNot { it.startsWith("Без категории") }
            notes to awaited()
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the payment was posted again EXPECT the first operation not restored`() = runBlocking {
        // Prepare
        val rule = RecurringOperationId(Uuid.parse(family.expense("date" to "2030-03-18")))
        val first = post(rule, TOMORROW)
        family.delete(first)
        val second = post(rule, TOMORROW)
        val expected = listOf(postedAgain(second, TODAY)) to listOf(second)

        // Do
        val actual = family.restore(first).notes() to live()

        // Check
        assertEquals(expected, actual)
    }

    /** Регулярный платёж, который ждут каждый день со вчера. */
    private suspend fun dailyRule(): RecurringOperationId = family.onPhone { koin ->
        val once = OneTimePlan.input(OperationInput(YESTERDAY, OperationDetails.Expense(family.card, 10_000, null, null), null, emptySet()))
        koin.get<RecurringOperationRepository>().create(once.copy(rule = once.rule.copy(count = null)))
    }

    @Test
    fun `WHEN one of two live postings of a repeating payment is deleted EXPECT no note that the payment waits`() = runBlocking {
        // Prepare
        val rule = dailyRule()
        val first = post(rule, YESTERDAY)
        family.delete(first)
        val second = post(rule, YESTERDAY)
        family.onPhone { it.get<OperationRepository>().restore(OperationId(Uuid.parse(first))) }
        val expected = Triple(emptyList<String>(), false, listOf(first))

        // Do
        val notes = family.delete(second).notes().filterNot { it.startsWith("Без категории") }
        val actual = Triple(notes, YESTERDAY in awaited(), live())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a repeating payment was posted again EXPECT the first operation not restored`() = runBlocking {
        // Prepare
        val rule = dailyRule()
        val first = post(rule, YESTERDAY, date = YESTERDAY)
        family.delete(first)
        val second = post(rule, YESTERDAY)
        val expected = listOf(postedAgain(second, TODAY))

        // Do
        val actual = family.restore(first).notes()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the payment of an operation dated later was posted again EXPECT it not restored`() = runBlocking {
        // Prepare
        val rule = dailyRule()
        val first = post(rule, YESTERDAY, date = TODAY)
        family.delete(first)
        val second = post(rule, YESTERDAY, date = YESTERDAY)
        // Срок в день самой операции есть, но он ждёт: сравнивать надо не с ним.
        family.clock.millis += 60_000
        family.delete(post(rule, TODAY))
        val expected = Triple("deleted", listOf(postedAgain(second, YESTERDAY)), listOf(second))

        // Do
        val reply = family.restore(first)
        val actual = Triple(reply.text("status"), reply.notes(), live())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only the next payment is posted on the date of the operation EXPECT it restored`() = runBlocking {
        // Prepare
        val rule = dailyRule()
        val first = post(rule, YESTERDAY, date = TODAY)
        family.delete(first)
        val next = post(rule, TODAY, date = TODAY)
        val expected = "done" to setOf(first, next)

        // Do
        val actual = family.restore(first).text("status") to live().toSet()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another operation of the payment was alive before the deletion EXPECT refusal with that operation`() = runBlocking {
        // Prepare
        val rule = dailyRule()
        val first = post(rule, YESTERDAY, date = YESTERDAY)
        family.delete(first)
        val second = post(rule, YESTERDAY, date = TODAY)
        family.onPhone { it.get<OperationRepository>().restore(OperationId(Uuid.parse(first))) }
        family.delete(second)
        val expected = listOf(postedAgain(first, YESTERDAY)) to listOf(first)

        // Do
        val actual = family.restore(second).notes() to live()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a refused restore is repeated after the other operation is deleted EXPECT the same answer and nothing restored`() = runBlocking {
        // Prepare
        val rule = dailyRule()
        val first = post(rule, YESTERDAY, date = TODAY)
        family.delete(first)
        val second = post(rule, YESTERDAY)
        val refused = restoreOnce(first)
        family.onPhone { it.get<OperationRepository>().delete(OperationId(Uuid.parse(second))) }
        val expected = JsonObject(refused.json + ("repeated" to JsonPrimitive(true))) to emptyList<String>()

        // Do
        val actual = restoreOnce(first).json to live()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a done restore is repeated after the operation is deleted and posted again EXPECT the same answer and one operation`() =
        runBlocking {
            // Prepare
            val rule = dailyRule()
            val first = post(rule, YESTERDAY, date = TODAY)
            family.delete(first)
            val done = restoreOnce(first)
            family.delete(first)
            val second = post(rule, YESTERDAY)
            val expected = JsonObject(done.json + ("repeated" to JsonPrimitive(true))) to listOf(second)

            // Do
            val actual = restoreOnce(first).json to live()

            // Check
            assertEquals(expected, actual)
        }

    @Test
    fun `WHEN the payment was skipped after the deletion EXPECT the operation restored`() = runBlocking {
        // Prepare
        val rule = dailyRule()
        val posted = post(rule, YESTERDAY, date = YESTERDAY)
        family.delete(posted)
        family.onPhone { it.get<RecurringOperationRepository>().skip(rule, YESTERDAY) }
        val expected = "done" to listOf(posted)

        // Do
        val actual = family.restore(posted).text("status") to live()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a planned operation was moved and posted on the new date EXPECT the first one not restored`() = runBlocking {
        // Prepare
        val rule = family.expense("date" to "2030-03-18")
        val first = post(RecurringOperationId(Uuid.parse(rule)), TOMORROW)
        family.delete(first)
        family.update(rule, "date" to "2030-03-20")
        val second = post(RecurringOperationId(Uuid.parse(rule)), LocalDate(2030, 3, 20))
        val expected = listOf(second)

        // Do
        family.restore(first)
        val actual = live()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the planned operation was moved after its posted one was deleted EXPECT restore to warn about both`() = runBlocking {
        // Prepare
        val rule = family.expense("date" to "2030-03-18")
        val posted = post(RecurringOperationId(Uuid.parse(rule)), TOMORROW)
        family.delete(posted)
        family.update(rule, "date" to "2030-03-20")
        val expected = stillWaits(rule, "2030-03-20")

        // Do
        val actual = family.restore(posted).notes().first()

        // Check
        assertEquals(expected, actual)
    }

    private suspend fun awaitedLater(): List<LocalDate> = awaited(through = LocalDate(2030, 4, 1))

    /** Правило ждёт 20-го, а его прежняя дата, 18-е, проведена живой операцией. */
    private suspend fun movedAfterPosting(): Pair<String, String> {
        val rule = family.expense("date" to "2030-03-18")
        val posted = post(RecurringOperationId(Uuid.parse(rule)), TOMORROW)
        family.delete(posted)
        family.update(rule, "date" to "2030-03-20")
        family.restore(posted)
        return rule to posted
    }

    @Test
    fun `WHEN the rule moved after posting is deleted and restored EXPECT its own date to stop and start waiting`() = runBlocking {
        // Prepare
        val (rule, posted) = movedAfterPosting()
        val expected = listOf(
            Triple("deleted", emptyList(), listOf(posted)), Triple("planned", listOf(LocalDate(2030, 3, 20)), listOf(posted)),
        )

        // Do
        val actual = listOf(suspend { family.delete(rule) }, { family.restore(rule) }).map { step ->
            val reply = step()
            Triple(if (reply.isError) reply.text else reply.text("status"), awaitedLater(), live())
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the rule moved after posting is skipped in the app EXPECT it found deleted and restored`() = runBlocking {
        // Prepare
        val (rule, _) = movedAfterPosting()
        family.onPhone { it.get<RecurringOperationRepository>().skip(RecurringOperationId(Uuid.parse(rule)), LocalDate(2030, 3, 20)) }
        val expected = Triple(listOf(rule to "2030-03-20"), "planned", listOf(LocalDate(2030, 3, 20)))

        // Do
        val found = family.call("search_operations", "status" to "deleted").list("operations").map { it.text("id") to it.text("date") }
        val restored = family.restore(rule)
        val actual = Triple(found, if (restored.isError) restored.text else restored.text("status"), awaitedLater())

        // Check
        assertEquals<Any>(expected, actual)
    }

    @Test
    fun `WHEN the rule moves to a day already posted or cancelled EXPECT refusal and nothing sent`() = runBlocking {
        // Prepare
        val (rule, posted) = movedAfterPosting()
        family.onPhone { it.get<RecurringOperationRepository>().skip(RecurringOperationId(Uuid.parse(rule)), LocalDate(2030, 3, 21)) }
        val expected = listOf(
            "На 2030-03-18 этот платёж уже проведён операцией $posted: выбери другую дату или поправь ту операцию",
            "На 2030-03-21 этот платёж уже отменён: выбери другую дату",
        ) to family.serverState()

        // Do
        val replies = listOf(family.update(rule, "date" to "2030-03-18"), family.update(rule, "date" to "2030-03-21"))
        val actual = replies.map { it.text } to family.serverState()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the first of two deleted postings is restored EXPECT the payment not waiting`() = runBlocking {
        // Prepare
        val rule = family.expense("date" to "2030-03-18")
        val ruleId = RecurringOperationId(Uuid.parse(rule))
        val first = post(ruleId, TOMORROW)
        family.delete(first)
        family.delete(post(ruleId, TOMORROW))
        val expected = emptyList<String>() to emptyList<LocalDate>()

        // Do
        val actual = family.restore(first).notes().filterNot { it.startsWith("Без категории") } to awaited()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the first of two deleted postings of a repeating payment is restored EXPECT it not waiting`() = runBlocking {
        // Prepare
        val rule = dailyRule()
        val first = post(rule, YESTERDAY, date = YESTERDAY)
        family.delete(first)
        family.delete(post(rule, YESTERDAY))
        val expected = emptyList<String>() to false

        // Do
        val actual = family.restore(first).notes().filterNot { it.startsWith("Без категории") } to (YESTERDAY in awaited())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the first of two deleted postings is restored EXPECT the planned operation posted with it`() = runBlocking {
        // Prepare
        val rule = family.expense("date" to "2030-03-18")
        val ruleId = RecurringOperationId(Uuid.parse(rule))
        val first = post(ruleId, TOMORROW)
        family.delete(first)
        val second = post(ruleId, TOMORROW)
        family.delete(second)
        family.restore(first)
        val expected = listOf(
            "Уже проведена: удаляй операцию $first",
            postedAgain(first, TODAY),
        )

        // Do
        val actual = listOf(family.delete(rule).text, family.restore(second).notes().single())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the payee of the deleted operation is gone EXPECT both back`() = runBlocking {
        // Prepare
        val payee: PayeeId = family.addPayee("Магазин")
        val id = family.addOnPhone(OperationDetails.Expense(family.card, 100, null, payee))
        family.onPhone { it.get<OperationRepository>().delete(OperationId(Uuid.parse(id))) }
        family.onPhone { it.get<PayeeRepository>().delete(payee) }
        val expected = false to listOf("Магазин")

        // Do
        val reply = family.restore(id)
        val actual = reply.isError to family.payees()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the category of the deleted operation is gone EXPECT both back`() = runBlocking {
        // Prepare
        val id = family.addOnPhone(OperationDetails.Expense(family.card, 100, family.taxi, null))
        family.onPhone { it.get<OperationRepository>().delete(OperationId(Uuid.parse(id))) }
        family.onPhone { it.get<CategoryRepository>().delete(family.taxi) }
        val expected = false to true

        // Do
        val reply = family.restore(id)
        var back = false
        family.onPhone { phone -> back = phone.get<CategoryRepository>().observeCategories().first().any { it.id == family.taxi } }
        val actual = reply.isError to back

        // Check
        assertEquals(expected, actual)
    }
}
