package app.moneta.connector.operations

import app.moneta.connector.accountInput
import app.moneta.connector.reply
import app.moneta.connector.tool.writeTool
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.model.account.goal.SavingsGoalInput
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.recurring.OneTimePlan
import app.moneta.core.model.recurring.toInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.tag.TagInput
import app.moneta.sync.protocol.merge.EntityType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.YearMonth
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

class AddOperationTest {
    private val family = TestFamily()

    @BeforeTest
    fun setUp() = runBlocking { family.setUp() }

    @AfterTest
    fun tearDown() = runBlocking { family.close() }

    @Test
    fun `WHEN an expense is added EXPECT the whole operation and its envelope in the answer`() = runBlocking {
        // Prepare
        val expected = parse(
            """{"status":"done","kind":"expense","date":"2030-03-17","amount":"1200.50 AMD","account":"Карта",
            "category":"Еда / Кафе","payee":"Кофейня","comment":"Обед","tags":["ai"],
            "budget":{"envelope":"Еда / Кафе","month":"2030-03","available":"-1200.50 AMD","overspent":true},
            "created":["получатель «Кофейня»"]}""",
        )

        // Do
        val reply = family.add(
            "kind" to "expense", "account" to "карта", "amount" to "1200.50", "category" to "Еда / Кафе", "payee" to "Кофейня",
            "comment" to " Обед ",
        )
        val actual = JsonObject(reply.json - "id")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN every kind is added EXPECT the same operations on the phone`() = runBlocking {
        // Prepare
        val friend = family.addPayee("Арам")
        val expected = setOf(
            OperationDetails.Expense(family.card, 10_000, family.taxi, null),
            OperationDetails.Income(family.card, 20_000, family.salary, null),
            OperationDetails.Transfer(family.card, 30_000, family.cash, 30_000, null),
            OperationDetails.Transfer(family.card, 40_000, family.deposit, 40_000, family.food),
            OperationDetails.Debt(family.card, 50_000, DebtDirection.GIVEN, friend, family.food),
            OperationDetails.Debt(family.card, 60_000, DebtDirection.RECEIVED, friend),
        )

        // Do
        family.add("kind" to "expense", "account" to "Карта", "amount" to "100", "category" to "Такси")
        family.add("kind" to "income", "account" to "Карта", "amount" to "200", "category" to "Зарплата")
        family.add("kind" to "transfer", "account" to "Карта", "to_account" to "Наличные", "amount" to "300")
        family.add("kind" to "transfer", "account" to "Карта", "to_account" to "Вклад", "amount" to "400", "category" to "Еда")
        family.add(
            "kind" to "debt", "account" to "Карта", "amount" to "500", "payee" to "Арам", "debt_direction" to "given", "category" to "Еда",
        )
        family.add("kind" to "debt", "account" to "Карта", "amount" to "600", "payee" to "Арам", "debt_direction" to "received")
        val actual = family.operations().map { it.details }.toSet()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a transfer between currencies has both amounts EXPECT both saved as given`() = runBlocking {
        // Prepare
        val expected: OperationDetails = OperationDetails.Transfer(family.card, 4_100_000, family.dollars, 10_000, null)

        // Do
        family.add("kind" to "transfer", "account" to "Карта", "to_account" to "Доллары", "amount" to "41000", "to_amount" to "100")
        val actual = family.operations().single().details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a transfer between currencies has no received amount EXPECT a question and nothing sent`() = runBlocking {
        // Prepare
        val message = "Счета в разных валютах (AMD → USD): передай to_amount — сколько пришло в USD. " +
            "Не знаешь — спроси пользователя, по курсу не считай"
        val expected = message to family.serverState()

        // Do
        val reply = family.add("kind" to "transfer", "account" to "Карта", "to_account" to "Доллары", "amount" to "41000")
        val actual = reply.text to family.serverState()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an income has an expense category EXPECT a refund into its envelope`() = runBlocking {
        // Prepare
        val expected = listOf("true", "Такси", "500.00 AMD")

        // Do
        val reply = family.add("kind" to "income", "account" to "Карта", "amount" to "500", "category" to "Такси")
        val actual = listOf(reply.text("refund"), reply.budget("envelope"), reply.budget("available"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN required parameters are missing EXPECT each one named`() = runBlocking {
        // Prepare
        val expected = listOf("amount", "to_account", "payee", "debt_direction").map { "Не задан параметр «$it»" }

        // Do
        val actual = listOf(
            family.add("kind" to "expense", "account" to "Карта"),
            family.add("kind" to "transfer", "account" to "Карта", "amount" to "1"),
            family.add("kind" to "debt", "account" to "Карта", "amount" to "1", "debt_direction" to "given"),
            family.add("kind" to "debt", "account" to "Карта", "amount" to "1", "payee" to "Арам"),
        ).map { it.text }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a parameter does not fit the kind EXPECT an error naming both`() = runBlocking {
        // Prepare
        val values = mapOf("debt_direction" to "given", "payee" to "Арам", "to_account" to "Наличные", "goal" to "none")
        val unfit = listOf(
            "expense" to "to_account", "expense" to "to_amount", "expense" to "debt_direction", "income" to "to_account",
            "income" to "to_amount", "income" to "debt_direction", "transfer" to "payee", "transfer" to "debt_direction",
            "transfer" to "original_amount", "transfer" to "original_currency", "debt" to "to_account", "debt" to "to_amount",
            "debt" to "original_amount", "debt" to "original_currency", "debt" to "goal",
        )
        val expected = unfit.map { (kind, name) -> "Параметр «$name» не подходит для вида $kind" }

        // Do
        val actual = unfit.map { (kind, name) ->
            family.add("kind" to kind, "account" to "Карта", "amount" to "1", name to (values[name] ?: "1")).text
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the input breaks a rule of the entry screen EXPECT its explanation and nothing sent`() = runBlocking {
        // Prepare
        val expected = listOf(
            "Счёт «Старый счёт» в архиве: новую операцию на него не записать",
            "Счёт «Старый счёт» в архиве",
            "Категория «Старая категория» в архиве",
            "Категория «Зарплата» — для доходов, для расхода не подходит. Выбери другую из list_categories или не передавай category",
            "Для такой операции категория не нужна: перевод между счетами бюджета. Убери category",
            "Для такой операции категория не нужна: перевод в бюджет. Убери category",
            "Для такой операции категория не нужна: полученный долг. Убери category",
            "Счета перевода должны отличаться",
            "Счета в одной валюте: зачисление равно списанию, to_amount не нужен. Комиссию запиши отдельным расходом",
            "Дата 1930-03-17 похожа на опечатку: допустимы даты с 2000-01-01 по 2040-03-17",
            "Дата 2040-03-18 похожа на опечатку: допустимы даты с 2000-01-01 по 2040-03-17",
        ) to family.serverState()
        val expense = arrayOf("kind" to "expense", "account" to "Карта", "amount" to "1")
        val transfer = arrayOf("kind" to "transfer", "amount" to "1")

        // Do
        val replies = listOf(
            family.add("kind" to "expense", "account" to family.oldAccount.value, "amount" to "1"),
            family.add("kind" to "expense", "account" to "Старый счёт", "amount" to "1"),
            family.add(*expense, "category" to family.oldCategory.value),
            family.add(*expense, "category" to "Зарплата", "payee" to "Новый магазин"),
            family.add(*transfer, "account" to "Карта", "to_account" to "Наличные", "category" to "Еда"),
            family.add(*transfer, "account" to "Вклад", "to_account" to "Карта", "category" to "Еда"),
            family.add(
                "kind" to "debt", "account" to "Карта", "amount" to "1", "payee" to "Арам", "debt_direction" to "received",
                "category" to "Еда",
            ),
            family.add(*transfer, "account" to "Карта", "to_account" to "Карта"),
            family.add(*transfer, "account" to "Карта", "to_account" to "Наличные", "to_amount" to "2"),
            family.add(*expense, "date" to "1930-03-17"),
            family.add(*expense, "date" to "2040-03-18"),
        )
        val actual = replies.map { it.text } to family.serverState()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN names are given in part EXPECT the options with ids and nothing sent`() = runBlocking {
        // Prepare
        val payee = family.addPayee("Кофейня на углу")
        val (tag, goal) = family.onPhone { koin ->
            koin.get<TagRepository>().create(TagInput("отпуск летом", archived = false)) to
                koin.get<SavingsGoalRepository>().create(family.deposit, SavingsGoalInput("Ремонт кухни", 1_000, null))
        }
        fun refusal(what: String, name: String, id: Uuid) = "$what нет. Похожие: «$name» ($id). "
        val repeat = "Повтори вызов с id подходящего"
        val expected = listOf(
            refusal("Счёта «карт»", "Карта", family.card.value) + repeat,
            refusal("Категории «каф»", "Еда / Кафе", family.cafe.value) + repeat,
            refusal("Получателя «Кофейня»", "Кофейня на углу", payee.value) +
                "Передай id подходящего или new_payee=true, чтобы завести нового",
            refusal("Метки «отпуск»", "отпуск летом", tag.value) + "Передай id подходящего или new_tags=true, чтобы завести новую",
            refusal("Цели «ремонт»", "Ремонт кухни", goal.value) + repeat,
        ) to family.serverState()
        val expense = arrayOf("kind" to "expense", "account" to "Карта", "amount" to "1")

        // Do
        val replies = listOf(
            family.add("kind" to "expense", "account" to "карт", "amount" to "1"),
            family.add(*expense, "category" to "каф"),
            family.add(*expense, "payee" to "Кофейня"),
            family.add(*expense, "tags" to listOf("отпуск")),
            family.add("kind" to "income", "account" to "Вклад", "amount" to "1", "goal" to "ремонт"),
        )
        val actual = replies.map { it.text } to family.serverState()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a refused call is repeated with the ids EXPECT the operation saved under the same request`() = runBlocking {
        // Prepare
        val request = "request_id" to "same-request"
        val refused = family.add("kind" to "expense", "account" to "карт", "amount" to "1", "category" to "каф", request)
        val expected = listOf<Any>(true, listOf(OperationDetails.Expense(family.card, 100, family.cafe, null)))

        // Do
        family.add("kind" to "expense", "account" to family.card.value, "amount" to "1", "category" to family.cafe.value, request)
        val actual = listOf<Any>(refused.isError, family.operations().map { it.details })

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the date is in the future EXPECT a one-time rule and the losses named`() = runBlocking {
        // Prepare
        val input = OperationInput(TOMORROW, OperationDetails.Expense(family.card, 40_000, family.taxi, null), "В аэропорт", emptySet())
        val notes = listOf(plannedNote(TOMORROW), "Не сохранено: метки «поездка»; исходная сумма 1.00 USD")
        val expected = listOf<Any?>("planned", null, notes, 0, listOf(OneTimePlan.input(input)), emptyList<String>())

        // Do
        val reply = family.add(
            "kind" to "expense", "account" to "Карта", "amount" to "400", "category" to "Такси", "date" to "2030-03-18",
            "comment" to "В аэропорт", "tags" to listOf("поездка"), "original_amount" to "1", "original_currency" to "usd",
        )
        val actual = listOf<Any?>(
            reply.text("status"), reply.budget("envelope"), reply.notes(), family.operationRecords(), family.rules().map { it.toInput() },
            family.tags(),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an expense from a foreign account is added EXPECT the envelope the phone shows`() = runBlocking {
        // Prepare
        family.expense("category" to "Еда")
        val phoneEnvelope = suspend {
            val month = family.onPhone { (it.get<BudgetService>().observeMonth(YearMonth(2030, 3)).first() as BudgetSnapshot.Ready).month }
            (month as BudgetMonth.Active).envelopes.single { it.categoryId == family.food }.available.total.toDecimalString()
        }

        // Do
        val reply = family.add("kind" to "expense", "account" to "Доллары", "amount" to "10", "category" to "Еда")
        val expected = listOf("${phoneEnvelope()} AMD", "-4100.00 AMD")
        val actual = listOf(reply.budget("available"), reply.budget("available"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the operation is outside the envelopes EXPECT a note why`() = runBlocking {
        // Prepare
        family.onPhone { it.get<AccountRepository>().create(accountInput("Евро", 0, CurrencyCode("EUR"))) }
        val expected = listOf(
            null to listOf("Бюджет не меняется"),
            null to listOf("Нет курса EUR: операция пока не вошла в бюджет"),
            null to listOf("Месяц до начала бюджета"),
            "Без категории" to listOf("Без категории: операция попадёт в «Без категории»"),
            "Свободные" to emptyList(),
        )

        // Do
        val actual = listOf(
            family.add("kind" to "expense", "account" to "Вклад", "amount" to "1"),
            family.add("kind" to "expense", "account" to "Евро", "amount" to "1", "category" to "Еда"),
            family.add("kind" to "expense", "account" to "Карта", "amount" to "1", "category" to "Еда", "date" to "2029-12-31"),
            family.add("kind" to "expense", "account" to "Карта", "amount" to "1"),
            family.add("kind" to "income", "account" to "Карта", "amount" to "1", "category" to "Зарплата"),
        ).map { it.budget("envelope") to it.notes() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a transfer out of the budget has no category EXPECT it is taken from free money without a note`() = runBlocking {
        // Prepare
        val expected = "Свободные" to emptyList<String>()

        // Do
        val reply = family.add("kind" to "transfer", "account" to "Карта", "to_account" to "Вклад", "amount" to "400")
        val actual = reply.budget("envelope") to reply.notes()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the write fails after its payee is created EXPECT the payee never sent`() = runBlocking {
        // Prepare
        val broken = writeTool("broken", "Сбой", "Категории нет", destructive = false, input = { text("payee", "Получатель") }) { args ->
            createOnce(exists = { applyRefs(planRefs(args, OperationKind.EXPENSE, withTags = false)); false }) {
                val details = OperationDetails.Expense(family.card, 1, CategoryId(Uuid.random()), null)
                operations.create(OperationInput(TODAY, details, null, emptySet()))
            }
            JsonObject(emptyMap())
        }
        val args = JsonObject(mapOf("payee" to JsonPrimitive("Лишний"), "request_id" to JsonPrimitive("request-0001")))
        val expected = listOf<Any>(true, 0, 1)

        // Do
        val reply = family.harness.runner.call(family.alice, broken, args).reply()
        family.expense()
        val actual = listOf<Any>(
            reply.isError, family.backend.records(family.alice.familyId, EntityType.PAYEE).size, family.operationRecords(),
        )

        // Check
        assertEquals(expected, actual)
    }
}
