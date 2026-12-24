package app.moneta.server.connector

import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.AnalyticsService
import app.moneta.core.analytics.AnalyticsState
import app.moneta.core.analytics.report.capital
import app.moneta.core.analytics.report.categories
import app.moneta.core.analytics.report.incomeExpense
import app.moneta.core.analytics.report.pace
import app.moneta.core.analytics.report.payees
import app.moneta.core.analytics.report.top
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.rate.ExchangeRateInput
import app.moneta.core.model.rate.RateSource
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.server.db.update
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
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.yearMonth
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Инструменты A5 так, как их зовёт Claude: официальный клиент MCP, настоящий сервер, рядом телефон семьи. */
class RecurringAndReportsTest {
    private val resources = mutableListOf<AutoCloseable>()
    private val server by lazy { ConnectorServer().also { resources += it } }
    private val phone by lazy { Phone(server).also { resources += it } }
    private val client by lazy { runBlocking { connect() } }

    @AfterTest
    fun tearDown() {
        runBlocking { client.close() }
        resources.asReversed().forEach { it.close() }
    }

    private suspend fun connect(): Client {
        val token = server.connect(phone).second
        return server.http.mcpStreamableHttp(server.mcpUrl) { header(HttpHeaders.Authorization, "Bearer $token") }
    }

    private suspend fun call(tool: String, vararg args: Pair<String, Any?>): JsonObject {
        val result = client.callTool(tool, mapOf(*args))
        val text = (result.content.single() as TextContent).text
        check(result.isError != true) { text }
        return Json.parseToJsonElement(text).jsonObject
    }

    private fun JsonObject.text(name: String): String? = get(name)?.jsonPrimitive?.content
    private fun JsonObject.part(name: String): JsonObject = getValue(name).jsonObject
    private fun JsonObject.rows(name: String): List<JsonObject> = getValue(name).jsonArray.map { it.jsonObject }

    private fun rate(date: LocalDate, drams: Long) = server.db.tx {
        it.update(
            "insert into official_rate (date, currency, rate, source, fetched_at, revision) values (?::date, 'USD', ?, 'CBA', now(), nextval('rates_revision_seq'))",
            date.toString(), drams * 10_000_000_000,
        )
    }

    /** Всё — сегодняшним числом: тест не зависит от дня месяца. */
    private suspend fun seed() {
        phone.createFamily()
        rate(phone.today.minus(3, DateTimeUnit.DAY), 400)
        phone.get<SettingsRepository>().setMainCurrency(CurrencyCode("AMD"))
        phone.get<SettingsRepository>().setBudgetStartMonth(phone.today.yearMonth)
        val card = phone.account("Карта", 100_000_000)
        val dollars = phone.account("Доллары", 100_000, "USD")
        val food = phone.get<CategoryRepository>().create(CategoryInput(null, "Еда", CategoryKind.EXPENSE, archived = false, color = null, icon = null))
        val payees = phone.get<PayeeRepository>()
        val shop = payees.create("Магазин")
        val friend = payees.create("Арам")
        suspend fun add(details: OperationDetails) = phone.get<OperationRepository>().create(OperationInput(phone.today, details, null, emptySet()))
        add(OperationDetails.Income(card, 20_000_000, null, null))
        add(OperationDetails.Expense(card, 1_250_000, food, shop))
        add(OperationDetails.Expense(dollars, 1_000, food, null))
        add(OperationDetails.Debt(card, 300_000, DebtDirection.GIVEN, friend))
        phone.sync()
    }

    private suspend fun rulesOnPhone(): List<RecurringOperation> {
        phone.sync()
        return phone.get<RecurringOperationRepository>().observeRecurringOperations().first()
    }

    @Test
    fun `WHEN Claude creates, repeats, edits and disables a rule EXPECT one rule on the phone following each step`() = runBlocking {
        // Prepare
        seed()
        val start = phone.today.plus(5, DateTimeUnit.DAY)
        val args = arrayOf<Pair<String, Any?>>(
            "kind" to "expense", "account" to "Карта", "amount" to "5000", "category" to "Еда", "unit" to "week", "start_date" to start.toString(),
            "request_id" to "create-0001",
        )
        val expected = listOf(
            listOf(500_000L), "true", 1, "5000.00 AMD" to "6000.00 AMD", listOf(600_000L), listOf(start.toString()), "ended", emptyList<String>(),
        )

        // Do
        fun amounts(rules: List<RecurringOperation>) = rules.map { (it.details as OperationDetails.Expense).amountMinor }
        val id = call("create_recurring", *args).part("recurring").text("id")!!
        val created = amounts(rulesOnPhone())
        val repeated = call("create_recurring", *args).text("repeated")
        val count = rulesOnPhone().size
        val edit = call("update_recurring", "id" to id, "amount" to "6000", "request_id" to "update-0001")
        val edited = amounts(rulesOnPhone())
        val listed = call("list_recurring").rows("recurring").map { it.text("next_date") }
        val disabled = call("disable_recurring", "id" to id, "request_id" to "disable-0001").part("after").text("status")
        val left = call("list_recurring").rows("recurring").map { it.text("next_date") }
        val actual = listOf(created, repeated, count, edit.part("before").text("amount") to edit.part("after").text("amount"), edited, listed, disabled, left)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Claude asks for reports, debts and rates EXPECT the figures counted by hand`() = runBlocking {
        // Prepare
        seed()
        val expected = mapOf(
            // 12 500 + 10 USD по 400 = 16 500 на еду, 3 000 в долг — без категории.
            "categories" to listOf("19500.00 AMD", "16500.00 AMD", "3000.00 AMD"),
            "pace" to "19500.00 AMD",
            "compare" to "19500.00 AMD",
            "income_expense" to listOf("200000.00 AMD", "19500.00 AMD", "180500.00 AMD"),
            "review" to "19500.00 AMD",
            "payees" to listOf("Магазин", "Арам", "Без получателя"),
            "top" to listOf("12500.00 AMD", "4000.00 AMD", "3000.00 AMD"),
            // 1 000 000 + 400 000 + 200 000 − 16 500: деньги, данные в долг, остаются капиталом.
            "capital" to "1583500.00 AMD",
            "age_of_money" to "null",
            "subscriptions" to "0",
            "debts" to listOf("3000.00 AMD", "0.00 AMD"),
            "rates" to "10000.00 AMD",
        )

        // Do
        suspend fun report(name: String) = call("get_report", "report" to name)
        val categories = report("categories")
        val totals = report("income_expense").part("totals")
        val debts = call("list_debts")
        val actual = mapOf(
            "categories" to listOf(categories.text("total_amount")) + categories.rows("categories").map { it.text("amount") },
            "pace" to report("pace").text("spent"),
            "compare" to report("compare").text("total_amount"),
            "income_expense" to listOf("income", "expense", "saved").map { totals.text(it) },
            "review" to report("review").part("totals").text("expense"),
            "payees" to report("payees").rows("payees").map { it.text("payee") },
            "top" to report("top").rows("operations").map { it.text("amount") },
            "capital" to report("capital").text("total_amount"),
            "age_of_money" to report("age_of_money").text("days"),
            "subscriptions" to report("subscriptions").text("count"),
            "debts" to listOf(debts.text("owed_to_you"), debts.text("you_owe")),
            "rates" to call("get_rates", "currency" to "USD", "amount" to "25").text("result"),
        )

        // Check
        assertEquals(expected, actual)
    }

    /** Книга, которую строит телефон по своей базе и тем же курсам. */
    private suspend fun phoneBook(): AnalyticsBook {
        val dram = CurrencyCode("AMD")
        phone.get<ExchangeRateRepository>().upsert(
            ExchangeRateInput(phone.today.minus(3, DateTimeUnit.DAY), CurrencyCode("USD"), dram, FixedDecimal.parse("400"), RateSource.CBA),
        )
        val service = AnalyticsService(
            phone.get(), phone.get(), phone.get(), phone.get(), phone.get(), phone.get(), phone.get(), phone.get(), phone.get(), Dispatchers.Default,
        )
        return (service.observeBook().first() as AnalyticsState.Ready).book
    }

    @Test
    fun `WHEN Claude asks for reports EXPECT the figures the phone computes itself`() = runBlocking {
        // Prepare
        seed()
        val book = phoneBook()
        val month = AnalyticsPeriod.Month(phone.today.yearMonth)
        fun Money.shown() = "${toDecimalString()} ${currency.value}"
        val pace = book.pace(month)
        val totals = book.incomeExpense(month).totals
        val expected = listOf(
            book.categories(month).rows.map { it.amount.shown() },
            listOf(pace.spent.shown(), pace.uncategorizedSpent.shown()) + pace.envelopes.map { it.spent.shown() },
            listOf(totals.income, totals.expense, totals.savings).map { it.shown() },
            book.payees(month).rows.map { it.amount.shown() },
            book.top(month).rows.map { it.flow.operationId.value.toString() },
            book.capital(month).total.shown(),
        )

        // Do
        suspend fun report(name: String) = call("get_report", "report" to name)
        val claudePace = report("pace")
        val claudeTotals = report("income_expense").part("totals")
        val actual = listOf(
            report("categories").rows("categories").map { it.text("amount") },
            listOf(claudePace.text("spent"), claudePace.text("spent_without_category")) + claudePace.rows("envelopes").map { it.text("spent") },
            listOf("income", "expense", "saved").map { claudeTotals.text(it) },
            report("payees").rows("payees").map { it.text("amount") },
            report("top").rows("operations").map { it.text("id") },
            report("capital").text("total_amount"),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Claude asks about an old month in dollars EXPECT the old rate, or the gap named until it comes`() = runBlocking {
        // Prepare
        seed()
        val old = phone.today.minus(2, DateTimeUnit.YEAR)
        val dollars = phone.get<AccountRepository>().observeAccounts().first().first { it.name == "Доллары" }.id
        phone.get<OperationRepository>().create(OperationInput(old, OperationDetails.Expense(dollars, 1_000, null, null), null, emptySet()))
        phone.sync()
        val expected = listOf("0.00 AMD" to "1", "3500.00 AMD" to null)

        // Do
        suspend fun month() = call(
            "get_report", "report" to "categories", "from" to old.yearMonth.firstDay.toString(), "to" to old.yearMonth.lastDay.toString(),
        ).let { it.text("total_amount") to (it["incomplete"] as? JsonObject)?.text("operations") }
        val before = month()
        rate(old, 350)
        val actual = listOf(before, month())

        // Check
        assertEquals(expected, actual)
    }
}
