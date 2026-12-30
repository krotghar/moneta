package app.moneta.connector.budget

import app.moneta.connector.AMD
import app.moneta.connector.Harness
import app.moneta.connector.Reply
import app.moneta.connector.accountInput
import app.moneta.connector.principal
import app.moneta.connector.reply
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.model.budget.AllocationChange
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.BudgetRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.sync.protocol.api.OfficialRateDto
import app.moneta.sync.protocol.api.OfficialRateSource
import app.moneta.sync.protocol.merge.EntityType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.uuid.Uuid
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val MONTH = "2030-03"
private val SPENT_ON = LocalDate(2030, 3, 1)

private fun JsonObject.text(key: String): String? = get(key)?.jsonPrimitive?.content

private fun JsonObject.obj(key: String): JsonObject = getValue(key).jsonObject

private fun Reply.envelope(name: String): JsonObject =
    json.getValue("envelopes").jsonArray.map { it.jsonObject }.single { it.text("name") == name }

private fun Reply.change(name: String, key: String): Pair<String?, String?> =
    envelope(name).obj(key).let { it.text("before") to it.text("after") }

private fun Reply.free(): Pair<String?, String?> = json.obj("free").let { it.text("before") to it.text("after") }

private fun Reply.notes(): List<String> = (json["notes"] as? JsonArray)?.map { it.jsonPrimitive.content }.orEmpty()

/** Счёт с 1000.00 AMD, бюджет с января 2030, сегодня — март 2030. */
class BudgetToolsTest {
    private val harness = Harness()
    private val backend = harness.backend
    private val alice = principal()
    private val ids = mutableMapOf<String, String>()

    @BeforeTest
    fun setUp() = runBlocking {
        harness.seed(alice) { koin ->
            koin.get<SettingsRepository>().setMainCurrency(AMD)
            koin.get<SettingsRepository>().setBudgetStartMonth(YearMonth(2030, 1))
            koin.get<AccountRepository>().create(accountInput("Кошелёк", 100_000))
            val categories = koin.get<CategoryRepository>()
            listOf(
                Triple("Еда", CategoryKind.EXPENSE, false),
                Triple("Такси", CategoryKind.EXPENSE, false),
                Triple("A = B", CategoryKind.EXPENSE, false),
                Triple("Зарплата", CategoryKind.INCOME, false),
                Triple("Старое", CategoryKind.EXPENSE, true),
            ).forEach { (name, kind, archived) ->
                ids[name] = categories.create(CategoryInput(null, name, kind, archived, null, null)).value.toString()
            }
        }
    }

    @AfterTest
    fun tearDown() = runBlocking { harness.replicas.close() }

    private fun tool(name: String) = budgetTools.single { it.definition.name == name }

    private suspend fun budget(month: String = MONTH, on: Harness = harness) =
        on.call(alice, tool("get_budget"), "month" to month)

    private suspend fun set(
        vararg lines: String,
        mode: String = "set",
        month: String = MONTH,
        requestId: String = UUID.randomUUID().toString(),
    ): Reply {
        val arguments = JsonObject(
            mapOf(
                "month" to JsonPrimitive(month),
                "mode" to JsonPrimitive(mode),
                "envelopes" to JsonArray(lines.map(::JsonPrimitive)),
                "request_id" to JsonPrimitive(requestId),
            ),
        )
        return harness.runner.call(alice, tool("set_envelope"), arguments).reply()
    }

    private suspend fun move(from: String, to: String, amount: String, requestId: String = UUID.randomUUID().toString()) =
        harness.call(
            alice, tool("move_between_envelopes"),
            "from" to from, "to" to to, "month" to MONTH, "amount" to amount, "request_id" to requestId,
        )

    private fun allocations() = backend.records(alice.familyId, EntityType.BUDGET_ALLOCATION).map { it.fields }

    private fun id(category: String) = CategoryId(Uuid.parse(ids.getValue(category)))

    private suspend fun spend(
        amountMinor: Long,
        category: String?,
        currency: CurrencyCode = AMD,
        date: LocalDate = SPENT_ON,
    ) = harness.seed(alice) { koin ->
        val accounts = koin.get<AccountRepository>()
        val account = accounts.create(accountInput("Расходный $amountMinor ${currency.value}", 0, currency))
        koin.get<OperationRepository>().create(
            OperationInput(date, OperationDetails.Expense(account, amountMinor, category?.let(::id), null), null, emptySet()),
        )
    }

    private suspend fun subcategory(name: String, parent: String) = harness.seed(alice) {
        val created = it.get<CategoryRepository>()
            .create(CategoryInput(id(parent), name, CategoryKind.EXPENSE, false, null, null))
        ids[name] = created.value.toString()
    }

    private suspend fun category(name: String) = harness.seed(alice) {
        ids[name] = it.get<CategoryRepository>()
            .create(CategoryInput(null, name, CategoryKind.EXPENSE, false, null, null)).value.toString()
    }

    private suspend fun allocate(category: CategoryId, amount: Money, month: YearMonth = YearMonth(2030, 3)) = harness.seed(alice) {
        it.get<BudgetRepository>().setAllocations(listOf(AllocationChange(category, month, amount)))
    }

    /** Конверты ответа: имя, задет ли косвенно, «доступно» до и после. */
    private fun Reply.touched() = json.getValue("envelopes").jsonArray.map { it.jsonObject }.map {
        Triple(it.text("name"), it.text("indirect"), it.obj("available").let { change -> change.text("before") to change.text("after") })
    }

    @Test
    fun `WHEN the budget is read EXPECT the figures of the app`() = runBlocking {
        // Prepare
        set("Еда = 300")
        spend(10_000, "Еда")
        spend(500, null)
        val expected = listOf(
            "700.00 AMD", "300.00 AMD", "105.00 AMD", "200.00 AMD", "1" to "5.00 AMD", "300.00 AMD", "100.00 AMD", "200.00 AMD",
        )

        // Do
        val reply = budget()
        val totals = reply.json.obj("totals")
        val uncategorized = reply.json.obj("uncategorized")
        val food = reply.envelope("Еда")
        val actual = listOf(
            reply.json.text("free"), totals.text("allocated"), totals.text("spent"), food.text("available"),
            uncategorized.text("count") to uncategorized.text("amount"), food.text("allocated"), food.text("spent"),
            food.text("available"),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a part of the spending came back EXPECT the total less the refund, as in the rows`() = runBlocking {
        // Prepare
        spend(1_000_000, "Еда")
        spend(50_000, "Такси")
        harness.seed(alice) { koin ->
            val account = koin.get<AccountRepository>().create(accountInput("Возвраты", 0))
            koin.get<OperationRepository>()
                .create(OperationInput(SPENT_ON, OperationDetails.Income(account, 200_000, id("Еда"), null), null, emptySet()))
        }
        val expected = listOf("8500.00 AMD", "8000.00 AMD", "500.00 AMD")

        // Do
        val reply = budget()
        val actual = listOf(
            reply.json.obj("totals").text("spent"), reply.envelope("Еда").text("spent"), reply.envelope("Такси").text("spent"),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the budget is not configured EXPECT what is missing named`() = runBlocking {
        // Prepare
        val bob = principal()
        harness.seedAccount(bob)
        val expected = Reply("Бюджет не настроен: в приложении не выбраны основная валюта и месяц начала бюджета.", true)

        // Do
        val actual = harness.call(bob, tool("get_budget"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an amount is set and then added EXPECT set to replace and add to sum`() = runBlocking {
        // Prepare
        set("Еда = 100")
        val expected = listOf("100.00 AMD" to "50.00 AMD", "50.00 AMD" to "80.00 AMD")

        // Do
        val replaced = set("Еда = 50")
        val added = set("Еда = 30", mode = "add")
        val actual = listOf(replaced.change("Еда", "allocated"), added.change("Еда", "allocated"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN several envelopes are set EXPECT all of them in one push`() = runBlocking {
        // Prepare
        val pushes = AtomicInteger()
        backend.afterPush = { pushes.incrementAndGet() }
        val expected = listOf<Any>(
            1, 2, "1000.00 AMD" to "700.00 AMD", "0.00 AMD" to "100.00 AMD", "0.00 AMD" to "200.00 AMD",
        )

        // Do
        val reply = set("Еда = 100", "Такси = 200")
        val actual = listOf<Any>(
            pushes.get(), allocations().size, reply.free(), reply.change("Еда", "available"), reply.change("Такси", "available"),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a name contains the equals sign EXPECT the amount after the last one`() = runBlocking {
        // Prepare
        val expected = "0.00 AMD" to "100.00 AMD"

        // Do
        val actual = set("A = B = 100").change("A = B", "allocated")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the free money goes below zero EXPECT a note`() = runBlocking {
        // Prepare
        val expected = listOf("«Свободно» ушло в минус: -200.00 AMD")

        // Do
        val actual = set("Еда = 1200").notes()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an add is repeated with the same request_id EXPECT it applied once`() = runBlocking {
        // Prepare
        set("Еда = 100", mode = "add", requestId = "request-0001")
        val expected = "100.00 AMD"

        // Do
        set("Еда = 100", mode = "add", requestId = "request-0001")
        val actual = budget().envelope("Еда").text("allocated")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the answer to an add is lost EXPECT the repeat not to add twice`() = runBlocking {
        // Prepare
        backend.afterPush = { error("lost") }
        set("Еда = 100", mode = "add", requestId = "request-0001")
        backend.afterPush = {}
        val expected = listOf<Any?>(true, "100.00 AMD")

        // Do
        val repeated = set("Еда = 100", mode = "add", requestId = "request-0001")
        val actual = listOf<Any?>(repeated.isError, budget().envelope("Еда").text("allocated"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a change breaks a rule EXPECT its refusal and nothing changed`() = runBlocking {
        // Prepare
        set("Еда = 100")
        val before = allocations() to budget().json
        val calls: List<Pair<String, suspend () -> Reply>> = listOf(
            "Сумма должна быть больше нуля" to { set("Такси = 1", "Еда = 0", mode = "add") },
            "Сумма — положительное число вида 1200 или 1200.50, без пробелов и знака" to { set("Еда = -1") },
            "Конверт «Еда» указан дважды" to { set("Еда = 1", "еда = 2") },
            "Строка envelopes — в виде «Категория = сумма»" to { set("Такси = 1", "Еда 100") },
            "Нет категории «Нет такой». Есть: «A = B», «Еда», «Зарплата», «Такси»" to { set("Такси = 1", "Нет такой = 1") },
            "«Зарплата» — категория доходов, не конверт" to { set("Такси = 1", "${ids.getValue("Зарплата")} = 1") },
            "Категория «Старое» в архиве, и денег в её конверте нет" to { set("Такси = 1", "${ids.getValue("Старое")} = 1") },
            "«Без категории» — не конверт: его минус разбирают, назначая операциям категории." to
                { set("Такси = 1", "Без категории = 1") },
            "Бюджет начинается с 2030-01; более ранние месяцы — только чтение" to { set("Такси = 1", month = "2029-12") },
            "Месяц — не дальше чем на 60 месяцев вперёд" to { set("Такси = 1", month = "2035-04") },
            "Конвертов за вызов — от 1 до 50" to { set(*Array(51) { "Конверт $it = 1" }) },
            "Откуда и куда должны различаться" to { move("Еда", "Еда", "1") },
            "Сумма должна быть больше нуля" to { move("Еда", "Такси", "0") },
            "Откуда и куда должны различаться" to { move("free", "свободно", "1") },
            "«Зарплата» — категория доходов, не конверт" to { move("Еда", "Зарплата", "1") },
        )
        val expected = calls.map { Reply(it.first, true) } to before

        // Do
        val refused = calls.map { it.second() }
        val actual = refused to (allocations() to budget().json)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only a part of the name is given EXPECT the write refused with the match offered`() = runBlocking {
        // Prepare
        category("Домашние животные")
        val refusal = Reply(
            "Ничего не записано: точного имени «Дом» нет. Подходит: «Домашние животные» (${ids.getValue("Домашние животные")})",
            true,
        )
        val expected = listOf<Any>(refusal, refusal, refusal, emptyList<Any>())

        // Do
        val actual = listOf<Any>(set("Дом = 1000"), move("Дом", "free", "1"), move("free", "Дом", "1"), allocations())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a subcategory goes below zero and the parent covers it EXPECT the parent answered as indirect`() = runBlocking {
        // Prepare
        subcategory("Кафе", "Еда")
        set("Еда = 500")
        val expected = listOf(
            Triple("Кафе", null, "0.00 AMD" to "0.00 AMD"),
            Triple("Такси", null, "0.00 AMD" to "100.00 AMD"),
            Triple("Еда", "true", "500.00 AMD" to "400.00 AMD"),
        ) to listOf("Перерасход «Кафе» на 100.00 AMD покрыт деньгами «Еда»")

        // Do
        val reply = move("Кафе", "Такси", "100")
        val actual = reply.touched() to reply.notes()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money given to a parent covers a subcategory EXPECT the subcategory answered as indirect`() = runBlocking {
        // Prepare
        subcategory("Кафе", "Еда")
        spend(10_000, "Кафе")
        val expected = listOf(
            Triple("Еда", null, "0.00 AMD" to "0.00 AMD"),
            Triple("Кафе", "true", "-100.00 AMD" to "0.00 AMD"),
        ) to listOf("Перерасход «Кафе» на 100.00 AMD покрыт деньгами «Еда»")

        // Do
        val reply = move("free", "Еда", "100")
        val actual = reply.touched() to reply.notes()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a smaller amount of the parent uncovers a subcategory EXPECT a note about its minus`() = runBlocking {
        // Prepare
        subcategory("Кафе", "Еда")
        set("Еда = 100")
        spend(10_000, "Кафе")
        val expected = listOf("Конверт «Кафе» в минусе: -100.00 AMD")

        // Do
        val actual = set("Еда = 0").notes()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the minus of an envelope shrinks EXPECT no note about it`() = runBlocking {
        // Prepare
        spend(10_000, "Такси")
        val expected = emptyList<String>()

        // Do
        val actual = set("Такси = 50").notes()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the free money was below zero already EXPECT it said to stay there`() = runBlocking {
        // Prepare
        set("Еда = 1500")
        val expected = listOf("«Свободно» остаётся в минусе: -200.00 AMD")

        // Do
        val actual = set("Еда = 1200").notes()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a past month is changed EXPECT the free money of the current month and a note about it`() = runBlocking {
        // Prepare
        spend(30_000, "Еда", date = LocalDate(2030, 2, 1))
        set("Еда = 650")
        val expected = listOf<Any?>(
            "350.00 AMD" to "150.00 AMD",
            "50.00 AMD" to "-150.00 AMD",
            listOf("«Свободно» текущего месяца ушло в минус: -150.00 AMD"),
        )

        // Do
        val reply = set("Такси = 200", month = "2030-02")
        val current = reply.json.obj("current_free")
        val actual = listOf<Any?>(reply.free(), current.text("before") to current.text("after"), reply.notes())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a month before the start is read EXPECT reference figures without free and available money`() = runBlocking {
        // Prepare
        spend(10_000, "Еда", date = LocalDate(2029, 12, 1))
        val expected = listOf(null, "Месяц до начала бюджета: справочно", null, "100.00 AMD", null)

        // Do
        val reply = budget("2029-12")
        val food = reply.envelope("Еда")
        val actual = listOf(
            reply.json.text("free"), reply.json.text("note"), reply.json.obj("totals").text("available"),
            food.text("spent"), food.text("available"),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an archived envelope has money EXPECT it listed and editable by id`() = runBlocking {
        // Prepare
        allocate(id("Старое"), Money(10_000, AMD))
        val expected = "true" to ("100.00 AMD" to "50.00 AMD")

        // Do
        val archived = budget().envelope("Старое").text("archived")
        val actual = archived to set("${ids.getValue("Старое")} = 50").change("Старое", "allocated")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an archived envelope has only a spending and its refund EXPECT it listed and the write refused`() = runBlocking {
        // Prepare
        spend(5_000, "Старое")
        harness.seed(alice) { koin ->
            val account = koin.get<AccountRepository>().create(accountInput("Возвраты", 0))
            koin.get<OperationRepository>()
                .create(OperationInput(SPENT_ON, OperationDetails.Income(account, 5_000, id("Старое"), null), null, emptySet()))
        }
        val refusal = Reply("Категория «Старое» в архиве, и денег в её конверте нет", true)
        val expected = listOf<Any?>("0.00 AMD", refusal, 0)

        // Do
        val listed = budget().envelope("Старое").text("available")
        val refused = set("${ids.getValue("Старое")} = 50")
        val actual = listOf<Any?>(listed, refused, allocations().size)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the uncategorized envelope has money EXPECT it listed and movable`() = runBlocking {
        // Prepare
        allocate(CategoryId.UNCATEGORIZED, Money(10_000, AMD))
        val expected = "100.00 AMD" to ("100.00 AMD" to "60.00 AMD")

        // Do
        val listed = budget().envelope("Без категории").text("allocated")
        val actual = listed to move("Без категории", "free", "40").change("Без категории", "allocated")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an allocation is in another currency EXPECT add and move refused and set to replace it`() = runBlocking {
        // Prepare
        allocate(id("Еда"), Money(1_000, CurrencyCode("USD")))
        val refusal = Reply(
            "Сумма конверта «Еда» задана в USD, а не в основной валюте: задай новую сумму через set_envelope с mode=set",
            true,
        )
        val expected = listOf<Any>(refusal, refusal, "10.00 USD" to "50.00 AMD")

        // Do
        val added = set("Еда = 1", mode = "add")
        val moved = move("Еда", "free", "1")
        val actual = listOf<Any>(added, moved, set("Еда = 50").change("Еда", "allocated"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the sums overflow EXPECT refusal and nothing sent`() = runBlocking {
        // Prepare
        val huge = "90000000000000000"
        set("Еда = $huge")
        val before = allocations()
        val refusal = Reply("Сумма слишком большая", true)
        val expected = listOf<Any>(refusal, refusal, before)

        // Do
        val added = set("Еда = $huge", mode = "add")
        val second = set("Такси = $huge")
        val actual = listOf<Any>(added, second, allocations())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there is no rate at a change EXPECT the answer called incomplete`() = runBlocking {
        // Prepare
        harness.seed(alice) {
            it.get<AccountRepository>().create(accountInput("Доллары", 100, CurrencyCode("USD")))
        }
        val expected = "Цифры неполные: нет курса USD к основной валюте AMD, не учтено сумм: 1."

        // Do
        val actual = set("Еда = 1").json.text("incomplete")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a past month is read EXPECT uncategorized called incomplete by the current month`() = runBlocking {
        // Prepare
        spend(100, null, CurrencyCode("USD"))
        val expected = null to "Цифры неполные: нет курса USD к основной валюте AMD, не учтено сумм: 1."

        // Do
        val reply = budget("2030-02")
        val actual = reply.json.text("incomplete") to reply.json.obj("uncategorized").text("incomplete")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money is moved from the free money and back EXPECT both figures to follow`() = runBlocking {
        // Prepare
        val expected = listOf(
            ("1000.00 AMD" to "900.00 AMD") to ("0.00 AMD" to "100.00 AMD"),
            ("900.00 AMD" to "940.00 AMD") to ("100.00 AMD" to "60.00 AMD"),
        )

        // Do
        val taken = move("free", "Еда", "100")
        val returned = move("Еда", "Свободные", "40")
        val actual = listOf(
            taken.free() to taken.change("Еда", "allocated"),
            returned.free() to returned.change("Еда", "allocated"),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the source of a move goes below zero EXPECT a note about it`() = runBlocking {
        // Prepare
        val expected = listOf("Конверт «Еда» в минусе: -100.00 AMD")

        // Do
        val actual = move("Еда", "Такси", "100").notes()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a move is repeated with the same request_id EXPECT it applied once`() = runBlocking {
        // Prepare
        move("free", "Еда", "100", requestId = "request-0001")
        val expected = "100.00 AMD"

        // Do
        move("free", "Еда", "100", requestId = "request-0001")
        val actual = budget().envelope("Еда").text("allocated")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a category is named like the free money EXPECT the word refused`() = runBlocking {
        // Prepare
        harness.seed(alice) {
            it.get<CategoryRepository>().create(CategoryInput(null, "Свободные", CategoryKind.EXPENSE, false, null, null))
        }
        val expected = Reply("Есть и категория с таким именем: укажите free или id категории", true)

        // Do
        val actual = move("Свободные", "Еда", "1")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there is no rate EXPECT the figures called incomplete`() = runBlocking {
        // Prepare
        harness.seed(alice) {
            it.get<AccountRepository>().create(accountInput("Доллары", 100, CurrencyCode("USD")))
        }
        val expected = "Цифры неполные: нет курса USD к основной валюте AMD, не учтено сумм: 1."

        // Do
        val actual = budget().json.text("incomplete")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a budget account has no rate EXPECT the expected income called incomplete`() = runBlocking {
        // Prepare
        harness.seed(alice) {
            it.get<AccountRepository>().create(accountInput("Доллары", 0, CurrencyCode("USD")))
        }
        val expected = "Ожидаемые доходы могут быть неполными: нет курса USD к основной валюте AMD."

        // Do
        val actual = budget().json.obj("expected_income").text("incomplete")

        // Check
        assertEquals(expected, actual)
    }

    private fun usdRate(date: LocalDate, perUnit: String) =
        OfficialRateDto(date.toString(), "USD", FixedDecimal.parse(perUnit).scaled, OfficialRateSource.CBA, 0)

    /** Расход категории за месяц по расчёту другого устройства семьи. */
    private suspend fun spentOnAnotherDevice(category: String, month: YearMonth): String {
        var spent = Money.zero(AMD)
        harness.seed(alice) { koin ->
            val view = (koin.get<BudgetService>().observeMonth(month).first() as BudgetSnapshot.Ready).month as BudgetMonth.Active
            spent = -view.envelopes.single { it.categoryId == id(category) }.activity.total
        }
        return "${spent.toDecimalString()} ${spent.currency.value}"
    }

    @Test
    fun `WHEN the rate history appears on the server EXPECT the old month counted as on another device`() = runBlocking {
        // Prepare
        spend(10_000, "Еда", CurrencyCode("USD"), date = LocalDate(2030, 1, 15))
        val latest = usdRate(LocalDate(2030, 3, 17), "500")
        backend.rates[alice.familyId] = listOf(latest)
        val expected = listOf(
            "Цифры неполные: нет курса USD к основной валюте AMD, не учтено сумм: 1.", "0.00 AMD",
            null, "40000.00 AMD", "40000.00 AMD",
        )

        // Do
        val before = budget("2030-01")
        backend.rates[alice.familyId] = listOf(latest, usdRate(LocalDate(2030, 1, 1), "400"))
        val after = budget("2030-01")
        val actual = listOf(
            before.json.text("incomplete"), before.envelope("Еда").text("spent"),
            after.json.text("incomplete"), after.envelope("Еда").text("spent"),
            spentOnAnotherDevice("Еда", YearMonth(2030, 1)),
        )

        // Check
        assertEquals(expected, actual)
    }
}
