package app.moneta.connector.operations

import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.recurring.toInput
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.account.AccountInput
import app.moneta.sync.protocol.api.RejectReason
import app.moneta.sync.protocol.merge.EntityType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val EXPENSE = arrayOf(
    "kind" to "expense", "account" to "Карта", "amount" to "100", "category" to "Такси", "payee" to "Таксопарк",
    "request_id" to "request-0001",
)
private val PLANNED_EXPENSE = arrayOf(*EXPENSE, "date" to "2030-03-18")

class AddOperationReplayTest {
    private val family = TestFamily()

    @BeforeTest
    fun setUp() = runBlocking { family.setUp() }

    @AfterTest
    fun tearDown() = runBlocking { family.close() }

    @Test
    fun `WHEN the answer is lost EXPECT the repeat to answer with the saved operation`() = runBlocking {
        // Prepare
        family.loseNextAnswer()
        val lost = family.add(*EXPENSE)

        // Do
        val repeated = family.add(*EXPENSE)
        val saved = family.operations().map { it.id.value.toString() }
        val expected = listOf<Any?>(true, listOf(repeated.id), "true", "100.00 AMD")
        val actual = listOf<Any?>(lost.isError, saved, repeated.text("repeated"), repeated.text("amount"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the server restarts before the repeat EXPECT one operation and one payee`() = runBlocking {
        // Prepare
        family.loseNextAnswer()
        family.add(*EXPENSE)
        family.restart()
        val expected = listOf<Any?>("true", 1, listOf("Таксопарк"))

        // Do
        val repeated = family.add(*EXPENSE)
        val actual = listOf<Any?>(repeated.text("repeated"), family.operationRecords(), family.payees())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the date comes before the repeat EXPECT the planned operation still planned and single`() = runBlocking {
        // Prepare
        family.loseNextAnswer()
        family.add(*PLANNED_EXPENSE)
        family.restart()
        family.clock.millis += DAY_MILLIS
        val expected = listOf<Any?>("true", "planned", 1, 0)

        // Do
        val repeated = family.add(*PLANNED_EXPENSE)
        val actual = listOf<Any?>(repeated.text("repeated"), repeated.text("status"), family.rules().size, family.operationRecords())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the category is renamed and the account archived before the repeat EXPECT the saved operation answered`() = runBlocking {
        // Prepare
        family.loseNextAnswer()
        family.add(*EXPENSE)
        family.restart()
        family.onPhone { koin ->
            koin.get<CategoryRepository>()
                .update(family.taxi, CategoryInput(null, "Транспорт", CategoryKind.EXPENSE, archived = false, color = null, icon = null))
            val accounts = koin.get<AccountRepository>()
            val card = accounts.observeAccount(family.card).first()!!
            accounts.update(
                card.id,
                AccountInput(
                    card.name, card.type, card.currency, card.inBudget, archived = true, card.startBalance.amountMinor, card.startDate,
                    card.loanTerms,
                ),
            )
        }
        val expected = listOf<Any?>("true", "Транспорт", 1)

        // Do
        val repeated = family.add(*EXPENSE)
        val actual = listOf<Any?>(repeated.text("repeated"), repeated.text("category"), family.operationRecords())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the operation is deleted before the repeat EXPECT it to stay deleted`() = runBlocking {
        // Prepare
        val id = family.add(*EXPENSE).id
        family.onPhone { it.get<OperationRepository>().delete(OperationId(Uuid.parse(id))) }
        family.restart()
        val notes = listOf(savedBeforeNote(" (2030-03-17, 100.00 AMD)"), "Операцию уже удалили. Вернуть — restore_operation")
        val expected = listOf<Any?>(id, "deleted", notes, 1, 0)

        // Do
        val repeated = family.add(*EXPENSE)
        val actual = listOf<Any?>(
            repeated.id, repeated.text("status"), repeated.notes(), family.operationRecords(), family.operations().size,
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the planned operation is posted before the repeat EXPECT the posted one with its new id`() = runBlocking {
        // Prepare
        val id = family.add(*PLANNED_EXPENSE).id
        val posted = family.onPhone { koin ->
            val recurring = koin.get<RecurringOperationRepository>()
            val rule = recurring.observeRecurringOperations().first().single()
            recurring.post(rule.id, TOMORROW, OperationInput(TODAY, rule.details, rule.comment, emptySet())).value.toString()
        }
        family.restart()
        val notes = listOf(savedBeforeNote(" (2030-03-17, 100.00 AMD)"), "Запланированная операция проведена, id изменился")
        val expected = listOf<Any?>(posted, id, "done", notes, 1)

        // Do
        val repeated = family.add(*PLANNED_EXPENSE)
        val actual = listOf<Any?>(
            repeated.id, repeated.text("previous_id"), repeated.text("status"), repeated.notes(), family.operationRecords(),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the rule of the planned operation is deleted before the repeat EXPECT it to stay deleted`() = runBlocking {
        // Prepare
        val id = family.add(*PLANNED_EXPENSE).id
        family.onPhone { it.get<RecurringOperationRepository>().delete(RecurringOperationId(Uuid.parse(id))) }
        family.restart()
        val expected = listOf<Any>(parse("""{"id":"$id","status":"deleted","notes":["${savedBeforeNote()}"],"repeated":true}"""), 0)

        // Do
        val repeated = family.add(*PLANNED_EXPENSE)
        val actual = listOf<Any>(repeated.json, family.rules().size)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another operation comes with a used request after a restart EXPECT a note that it is not saved`() = runBlocking {
        // Prepare
        val id = family.add(*EXPENSE).id
        family.restart()
        val expected = listOf<Any?>(id, "100.00 AMD", listOf(savedBeforeNote(" (2030-03-17, 100.00 AMD)")), 1)

        // Do
        val reply = family.add("kind" to "expense", "account" to "Наличные", "amount" to "7", "request_id" to "request-0001")
        val actual = listOf<Any?>(reply.id, reply.text("amount"), reply.notes(), family.operationRecords())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the planned operation became a repeating one before the repeat EXPECT it named so and not added again`() = runBlocking {
        // Prepare
        val id = family.add(*PLANNED_EXPENSE).id
        family.onPhone { koin ->
            val recurring = koin.get<RecurringOperationRepository>()
            val rule = recurring.observeRecurringOperations().first().single()
            recurring.update(rule.id, rule.toInput().copy(rule = rule.rule.copy(count = null)))
        }
        family.restart()
        val notes = listOf(savedBeforeNote(" (2030-03-18, 100.00 AMD)"), "Теперь это регулярный платёж: смотри list_recurring")
        val expected = listOf<Any?>(id, "planned", notes, 1, 0)

        // Do
        val reply = family.add(*PLANNED_EXPENSE)
        val actual = listOf<Any?>(reply.id, reply.text("status"), reply.notes(), family.rules().size, family.operationRecords())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only the tag is accepted EXPECT the repeat refused and a new request to save one operation`() = runBlocking {
        // Prepare
        family.backend.reject = { record -> RejectReason.INVALID_VALUE.takeIf { record.type == EntityType.OPERATION } }
        val partly = family.add(*EXPENSE)
        family.backend.reject = { null }
        val expected = listOf<Any>(
            listOf(true, true, false), "Прошлая попытка могла сохраниться, проверьте текущее значение; для нового изменения нужен новый request_id",
            1, listOf("ai"), listOf("Таксопарк"),
        )

        // Do
        val repeated = family.add(*EXPENSE)
        val fresh = family.add(*EXPENSE, "request_id" to "request-0002")
        val actual = listOf<Any>(
            listOf(partly, repeated, fresh).map { it.isError }, repeated.text, family.operationRecords(), family.tags(), family.payees(),
        )

        // Check
        assertEquals(expected, actual)
    }
}
