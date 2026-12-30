package app.moneta.server.connector

import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.budget.PlannerExpectedRecurring
import app.moneta.core.budget.overspent
import app.moneta.core.model.budget.AllocationChange
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.goal.SavingsGoalInput
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.recurring.OneTimePlan
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.BudgetRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.core.model.repository.SettingsRepository
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.modelcontextprotocol.kotlin.sdk.client.Client
import io.modelcontextprotocol.kotlin.sdk.client.mcpStreamableHttp
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minus
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private val AMD = CurrencyCode("AMD")

private fun JsonObject.text(key: String): String? = get(key)?.jsonPrimitive?.content

private fun JsonObject.after(key: String): String? = getValue(key).jsonObject.text("after")

private fun JsonObject.named(list: String, name: String): JsonObject =
    getValue(list).jsonArray.map { it.jsonObject }.single { it.text("name") == name }

private fun Money.text() = "${toDecimalString()} ${currency.value}"

/** Инструменты бюджета, категорий и целей глазами официального клиента: цифры и правки те же, что у приложения. */
class BudgetToolsTest {
    private val resources = mutableListOf<AutoCloseable>()
    private val server by lazy { ConnectorServer().also { resources += it } }

    @AfterTest
    fun tearDown() = resources.asReversed().forEach { it.close() }

    /** Телефон с бюджетом: счёт с 1000.00, «Еда» и «Такси», расход 100.00 на еду и цели на счёте вне бюджета. */
    private inner class Family(val phone: Phone) {
        val month = YearMonth(phone.today.year, phone.today.month)
        private val budget = BudgetService(
            settings = phone.get(),
            accounts = phone.get(),
            categories = phone.get(),
            operations = phone.get(),
            budget = phone.get(),
            rates = phone.get(),
            expectedRecurring = PlannerExpectedRecurring(phone.get(), phone.get()),
            recurringPlanner = phone.get(),
            today = phone.get(),
            computeDispatcher = Dispatchers.Default,
        )
        var food = CategoryId.UNCATEGORIZED

        suspend fun seed() {
            phone.createFamily()
            val start = LocalDate(month.year, month.month, 1).minus(2, DateTimeUnit.MONTH)
            phone.get<SettingsRepository>().setMainCurrency(AMD)
            phone.get<SettingsRepository>().setBudgetStartMonth(YearMonth(start.year, start.month))
            val card = phone.account("Карта", 100_000)
            val categories = phone.get<CategoryRepository>()
            suspend fun category(name: String) =
                categories.create(CategoryInput(null, name, CategoryKind.EXPENSE, archived = false, color = null, icon = null))
            food = category("Еда")
            category("Такси")
            phone.get<OperationRepository>()
                .create(OperationInput(phone.today, OperationDetails.Expense(card, 10_000, food, null), null, emptySet()))
            val savings = phone.get<AccountRepository>().create(
                AccountInput("Копилка", AccountType.CASH, AMD, false, false, 100_000, LocalDate(2024, 1, 1), null),
            )
            val goals = phone.get<SavingsGoalRepository>()
            listOf("Отпуск", "Ремонт").forEach { goals.create(savings, SavingsGoalInput(it, 40_000, null)) }
            phone.sync()
        }

        /**
         * Данные, на которых в `get_budget` есть всё: перенос, покрытие родителем, возврат, перерасход, «Без категории»,
         * ожидаемые доход и расход по правилам и операция в валюте без курса.
         */
        suspend fun enrich() {
            val categories = phone.get<CategoryRepository>()
            suspend fun category(name: String, parent: CategoryId? = null) =
                categories.create(CategoryInput(parent, name, CategoryKind.EXPENSE, archived = false, color = null, icon = null))
            val cafe = category("Кафе", food)
            val clothes = category("Одежда")
            val taxi = categories.observeCategories().first().single { it.name == "Такси" }.id
            val previous = LocalDate(month.year, month.month, 1).minus(1, DateTimeUnit.MONTH)
            phone.get<BudgetRepository>().setAllocations(
                listOf(
                    AllocationChange(taxi, YearMonth(previous.year, previous.month), Money(30_000, AMD)),
                    AllocationChange(taxi, month, Money(10_000, AMD)),
                    AllocationChange(food, month, Money(50_000, AMD)),
                ),
            )
            val card = phone.get<AccountRepository>().observeAccounts().first().single { it.name == "Карта" }.id
            val dollars = phone.account("Доллары", 0, "USD")
            fun today(details: OperationDetails) = OperationInput(phone.today, details, null, emptySet())
            val operations = phone.get<OperationRepository>()
            operations.create(today(OperationDetails.Expense(card, 12_000, cafe, null)))
            operations.create(today(OperationDetails.Income(card, 3_000, taxi, null)))
            operations.create(today(OperationDetails.Expense(card, 7_000, clothes, null)))
            operations.create(today(OperationDetails.Expense(card, 500, null, null)))
            operations.create(today(OperationDetails.Expense(dollars, 100, food, null)))
            val rules = phone.get<RecurringOperationRepository>()
            rules.create(OneTimePlan.input(today(OperationDetails.Income(card, 20_000, null, null))))
            rules.create(OneTimePlan.input(today(OperationDetails.Expense(card, 4_500, taxi, null))))
            phone.sync()
        }

        /** Ответ `get_budget`, собранный из полей снимка месяца на телефоне. */
        suspend fun budgetAnswer(): JsonObject {
            val snapshot = budget.observeMonth(month).first() as BudgetSnapshot.Ready
            val view = snapshot.month as BudgetMonth.Active
            val categories = phone.get<CategoryRepository>().observeCategories().first().associateBy { it.id }
            val lines = view.envelopes.flatMap { it.activity.lines }.map { it.amount }
            val refunds = lines.filter { it.amountMinor > 0 }.sum(AMD)
            val overspent = view.overspent()
            val expectedIncome = snapshot.expectedIncome
            // Без этого сравнение могло бы сойтись на пустых полях.
            check(
                !refunds.isZero && overspent.isNotEmpty() && snapshot.uncategorized.isNotEmpty() && view.warnings.isNotEmpty() &&
                    expectedIncome.items.isNotEmpty() && view.envelopes.any { !it.carryover.total.isZero } &&
                    view.envelopes.any { it.covered.total.amountMinor > 0 } && view.envelopes.any { !it.expected.total.isZero },
            )
            return buildJsonObject {
                put("month", view.month.toString())
                put("main_currency", view.mainCurrency.value)
                put("start_month", view.startMonth.toString())
                put("free", view.free.total.text())
                putJsonObject("totals") {
                    put("allocated", view.envelopes.map { it.allocated.total }.sum(AMD).text())
                    put("spent", (-view.envelopes.map { it.activity.total }.sum(AMD)).text())
                    put("refunds", refunds.text())
                    put("available", view.envelopes.map { it.available.total }.sum(AMD).text())
                }
                putJsonObject("overspent") {
                    put("count", overspent.size)
                    put("total", (-overspent.map { it.available.total }.sum(AMD)).text())
                }
                putJsonObject("uncategorized") {
                    put("count", snapshot.uncategorized.size)
                    put("amount", (-snapshot.uncategorized.map { it.amount }.sum(AMD)).text())
                }
                putJsonObject("expected_income") {
                    put("count", expectedIncome.items.size)
                    put("total", expectedIncome.total!!.text())
                    put("incomplete", "Ожидаемые доходы могут быть неполными: нет курса USD к основной валюте AMD.")
                }
                put("expected_expenses", view.envelopes.map { it.expected.total }.sum(AMD).text())
                put("incomplete", "Цифры неполные: нет курса USD к основной валюте AMD, не учтено сумм: ${view.warnings.size}.")
                putJsonArray("envelopes") {
                    view.envelopes.filter {
                        it.categoryId != CategoryId.UNCATEGORIZED || !it.allocated.total.isZero || it.available.total.amountMinor > 0
                    }.forEach { envelope ->
                        val category = categories.getValue(envelope.categoryId)
                        add(
                            buildJsonObject {
                                put("id", envelope.categoryId.value.toString())
                                put("name", category.name)
                                category.parentId?.let { put("parent", categories.getValue(it).name) }
                                put("allocated", envelope.allocated.total.text())
                                put("spent", (-envelope.activity.total).text())
                                put("available", envelope.available.total.text())
                                if (!envelope.carryover.total.isZero) put("carryover", envelope.carryover.total.text())
                                val covered = envelope.covered.total
                                if (covered.amountMinor > 0) put("covered_by_parent", covered.text())
                                if (covered.amountMinor < 0) put("covered_children", (-covered).text())
                                if (!envelope.expected.total.isZero) put("expected", envelope.expected.total.text())
                                if (envelope.isOverspent) put("overspent", true)
                                if (category.archived) put("archived", true)
                            },
                        )
                    }
                }
            }
        }

        /** «Свободно», затем «распределено» и «доступно» по [names], как на экране телефона. */
        suspend fun figures(vararg names: String): List<String> {
            val view = (budget.observeMonth(month).first() as BudgetSnapshot.Ready).month as BudgetMonth.Active
            val ids = phone.get<CategoryRepository>().observeCategories().first().associate { it.name to it.id }
            return listOf(view.free.total.text()) + names.flatMap { name ->
                val envelope = view.envelopes.single { it.categoryId == ids.getValue(name) }
                listOf(envelope.allocated.total.text(), envelope.available.total.text())
            }
        }

        /** Накоплено в целях по имени, по движениям на телефоне. */
        suspend fun saved(): Map<String, String> {
            val goals = phone.get<SavingsGoalRepository>()
            val moves = goals.observeMoves().first()
            return goals.observeGoals().first().associate { goal ->
                goal.name to Money(moves.filter { it.goalId == goal.id }.sumOf { it.amountMinor!! }, AMD).text()
            }
        }
    }

    private suspend fun family(): Family = Family(Phone(server).also { resources += it }).also { it.seed() }

    private suspend fun client(family: Family): Client {
        val token = server.connect(family.phone).second
        return server.http.mcpStreamableHttp(server.mcpUrl) { header(HttpHeaders.Authorization, "Bearer $token") }
    }

    private suspend fun Client.answer(tool: String, vararg args: Pair<String, Any>): JsonObject {
        val result = callTool(tool, args.toMap())
        val text = (result.content.single() as TextContent).text
        check(result.isError != true) { text }
        return Json.parseToJsonElement(text).jsonObject
    }

    private fun requestId() = "request_id" to UUID.randomUUID().toString()

    @Test
    fun `WHEN the budget is read EXPECT the figures of the phone`() = runBlocking {
        // Prepare
        val family = family()
        family.enrich()
        val client = client(family)
        val expected = family.budgetAnswer()

        // Do
        val actual = JsonObject(client.answer("get_budget") - "notes")
        client.close()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelopes are set and moved EXPECT the phone to see the answered figures`() = runBlocking {
        // Prepare
        val family = family()
        val client = client(family)

        // Do
        client.answer(
            "set_envelope",
            "month" to family.month.toString(), "mode" to "set", "envelopes" to listOf("Еда = 300", "Такси = 200"), requestId(),
        )
        val reply = client.answer(
            "move_between_envelopes",
            "from" to "Такси", "to" to "Еда", "month" to family.month.toString(), "amount" to "50", requestId(),
        )
        client.close()
        family.phone.sync()
        val expected = listOf(reply.after("free")) + listOf("Еда", "Такси").flatMap { name ->
            val envelope = reply.named("envelopes", name)
            listOf(envelope.after("allocated"), envelope.after("available"))
        }
        val actual = family.figures("Еда", "Такси")

        // Check
        assertEquals<List<String?>>(expected, actual)
    }

    @Test
    fun `WHEN a category is created and renamed EXPECT the phone to see it`() = runBlocking {
        // Prepare
        val family = family()
        val client = client(family)
        val expected = "Доставка" to family.food

        // Do
        val created = client.answer("create_category", "name" to "Кафе", "parent" to "Еда", requestId())
        client.answer("rename_category", "category" to created.text("id")!!, "name" to "Доставка", requestId())
        client.close()
        family.phone.sync()
        val stored = family.phone.get<CategoryRepository>().observeCategories().first()
            .single { it.id.value.toString() == created.text("id") }
        val actual = stored.name to stored.parentId

        // Check
        assertEquals<Pair<String, CategoryId?>>(expected, actual)
    }

    @Test
    fun `WHEN goals are funded and moved EXPECT the phone and the list to agree`() = runBlocking {
        // Prepare
        val family = family()
        val client = client(family)
        val amounts = mapOf("Отпуск" to "70.00 AMD", "Ремонт" to "30.00 AMD")
        val expected = amounts to amounts

        // Do
        client.answer("fund_goal", "goal" to "Отпуск", "amount" to "100", requestId())
        client.answer("move_between_goals", "from" to "Отпуск", "to" to "Ремонт", "amount" to "30", requestId())
        val listed = client.answer("list_goals").getValue("goals").jsonArray.associate {
            it.jsonObject.text("name")!! to it.jsonObject.text("saved")!!
        }
        client.close()
        family.phone.sync()
        val actual = listed to family.saved()

        // Check
        assertEquals(expected, actual)
    }
}
