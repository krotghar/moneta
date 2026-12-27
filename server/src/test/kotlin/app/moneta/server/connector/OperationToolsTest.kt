package app.moneta.server.connector

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.RecurringPlan
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.model.repository.TagRepository
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.modelcontextprotocol.kotlin.sdk.client.Client
import io.modelcontextprotocol.kotlin.sdk.client.mcpStreamableHttp
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val EXPENSE = mapOf("kind" to "expense", "account" to "Карта", "amount" to "12.50", "request_id" to "request-0001")

/** Инструменты операций через официальный клиент MCP; результат проверяется на телефоне семьи. */
class OperationToolsTest {
    private val server = ConnectorServer()
    private val phone = Phone(server)
    private lateinit var client: Client
    private var card: Uuid = Uuid.NIL
    private var cash: Uuid = Uuid.NIL
    private var food: Uuid = Uuid.NIL
    private var friend: Uuid = Uuid.NIL
    private var requests = 0

    @BeforeTest
    fun setUp() = runBlocking {
        phone.createFamily()
        phone.get<SettingsRepository>().setMainCurrency(CurrencyCode("AMD"))
        card = phone.account("Карта", 1_000_000).value
        cash = phone.account("Наличные", 5_000).value
        food = phone.get<CategoryRepository>()
            .create(CategoryInput(null, "Еда", CategoryKind.EXPENSE, archived = false, color = null, icon = null)).value
        friend = phone.get<PayeeRepository>().create("Арам").value
        phone.sync()
        val token = server.connect(phone).second
        client = server.http.mcpStreamableHttp(server.mcpUrl) { header(HttpHeaders.Authorization, "Bearer $token") }
    }

    @AfterTest
    fun tearDown() {
        runBlocking { client.close() }
        phone.close()
        server.close()
    }

    private suspend fun call(tool: String, args: Map<String, Any?>): JsonObject {
        val result: CallToolResult = client.callTool(tool, args)
        val text = (result.content.single() as TextContent).text
        check(result.isError != true) { text }
        return Json.parseToJsonElement(text).jsonObject
    }

    private suspend fun write(tool: String, vararg args: Pair<String, Any?>): JsonObject =
        call(tool, mapOf<String, Any?>("request_id" to "request-${1000 + requests++}") + args)

    private fun JsonObject.text(name: String) = get(name)?.jsonPrimitive?.content

    private suspend fun phoneOperations(): List<Operation> {
        phone.sync()
        return phone.get<OperationRepository>().observeOperations().first()
    }

    /** Даты запланированного, которые телефон ещё ждёт. */
    private suspend fun awaited(through: LocalDate): List<LocalDate> {
        phone.sync()
        val recurring = phone.get<RecurringOperationRepository>()
        return RecurringPlan.expected(recurring.observeRecurringOperations().first(), recurring.observeHandled().first(), through).map { it.date }
    }

    @Test
    fun `WHEN the tools are listed EXPECT the six with their required parameters and hints`() = runBlocking {
        // Prepare
        val expected = mapOf(
            "add_operation" to (setOf("kind", "account", "request_id") to false),
            "update_operation" to (setOf("id", "request_id") to true),
            "delete_operation" to (setOf("id", "request_id") to true),
            "restore_operation" to (setOf("id", "request_id") to false),
            "search_operations" to (emptySet<String>() to null),
            "summarize_operations" to (setOf("group_by") to null),
        )

        // Do
        val actual = client.listTools().tools.filter { it.name in expected }
            .associate { it.name to (it.inputSchema.required.orEmpty().toSet() to it.annotations?.destructiveHint) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN every kind is added EXPECT the phone to get them tagged with the same balances`() = runBlocking {
        // Prepare
        val details = setOf(
            OperationDetails.Expense(AccountId(card), 1_250, CategoryId(food), null),
            OperationDetails.Income(AccountId(card), 70_000, null, null),
            OperationDetails.Transfer(AccountId(card), 30_000, AccountId(cash), 30_000, null),
            OperationDetails.Debt(AccountId(card), 2_000, DebtDirection.GIVEN, PayeeId(friend)),
        )

        // Do
        write("add_operation", "kind" to "expense", "account" to "Карта", "amount" to "12.50", "category" to "Еда")
        write("add_operation", "kind" to "income", "account" to "Карта", "amount" to "700")
        write("add_operation", "kind" to "transfer", "account" to "Карта", "to_account" to "Наличные", "amount" to "300")
        write("add_operation", "kind" to "debt", "account" to "Карта", "amount" to "20", "payee" to "Арам", "debt_direction" to "given")
        val balances = call("list_accounts", emptyMap()).getValue("accounts").jsonArray
            .associate { it.jsonObject.text("name")!! to it.jsonObject.text("balance")!! }
        val operations = phoneOperations()
        val ai = phone.get<TagRepository>().observeTags().first().single { it.name == "ai" }.id
        val expected = Triple(details, setOf(setOf(ai)), phone.balances())
        val actual = Triple(operations.map { it.details }.toSet(), operations.map { it.tagIds }.toSet(), balances)

        // Check
        assertEquals<Any>(expected, actual)
    }

    @Test
    fun `WHEN one request comes twice and at once EXPECT one operation on the phone`() = runBlocking(Dispatchers.Default) {
        // Prepare
        val expected = 1 to 1

        // Do
        val ids = List(2) { async { call("add_operation", EXPENSE).text("id") } }.awaitAll() + call("add_operation", EXPENSE).text("id")
        val actual = ids.distinct().size to phoneOperations().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an operation is edited, deleted and restored EXPECT the phone to agree with every answer`() = runBlocking {
        // Prepare
        val id = write("add_operation", "kind" to "expense", "account" to "Карта", "amount" to "10").text("id")!!
        val expected = listOf("done" to 2_500L, "deleted" to null, "done" to 2_500L)

        // Do
        val actual = listOf(
            "update_operation" to arrayOf("id" to id, "amount" to "25"),
            "delete_operation" to arrayOf("id" to id),
            "restore_operation" to arrayOf("id" to id),
        ).map { (tool, args) ->
            val status = write(tool, *args).text("status")
            val saved = phoneOperations().singleOrNull { it.id == OperationId(Uuid.parse(id)) }
            status to (saved?.details as OperationDetails.Expense?)?.amountMinor
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the date is in the future EXPECT the phone to wait for it until it is deleted`() = runBlocking {
        // Prepare
        val date = phone.today.plus(DatePeriod(days = 3))
        val expected = listOf(listOf(date), 0, emptyList<LocalDate>())

        // Do
        val id = write("add_operation", "kind" to "expense", "account" to "Карта", "amount" to "10", "date" to date.toString()).text("id")
        val waiting = awaited(date)
        val operations = phoneOperations().size
        write("delete_operation", "id" to id)
        val actual = listOf(waiting, operations, awaited(date))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the phone writes an operation EXPECT search and summary to see it`() = runBlocking {
        // Prepare
        val details = OperationDetails.Expense(AccountId(card), 4_200, CategoryId(food), null)
        val id = phone.get<OperationRepository>().create(OperationInput(phone.today, details, "Обед", emptySet())).value.toString()
        phone.sync()
        val expected = listOf(id, "42.00 AMD", "Еда")

        // Do
        val found = call("search_operations", mapOf("text" to "обед")).getValue("operations").jsonArray.single().jsonObject
        val summary = call("summarize_operations", mapOf("group_by" to "category"))
        val actual = listOf(
            found.text("id"), summary.text("total_amount"), summary.getValue("rows").jsonArray.single().jsonObject.text("name"),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another device posted the payment again EXPECT the deleted operation not restored twice over`() = runBlocking {
        // Prepare
        val due = phone.today.minus(DatePeriod(days = 2))
        val details = OperationDetails.Expense(AccountId(card), 10_000, null, null)
        val rules = phone.get<RecurringOperationRepository>()
        val rule = rules.create(RecurringOperationInput(details, null, RecurrenceRule(due, null, PeriodUnit.MONTH, 1)))
        val first = rules.post(rule, due, OperationInput(phone.today, details, null, emptySet()))
        phone.sync()
        write("delete_operation", "id" to first.value.toString())
        val second = Phone(server).use { other ->
            other.engine.join(server.url, phone.engine.createInvite().code, "Member", "Tablet")
            other.get<RecurringOperationRepository>().post(rule, due, OperationInput(due, details, null, emptySet())).also { other.sync() }
        }
        val refusal = "Операция не возвращена. Этот платёж уже провели заново: операция ${second.value}, $due, 100.00 AMD. Возврат создал бы дубль"
        val expected = Triple("deleted", refusal, listOf(second))

        // Do
        val reply = write("restore_operation", "id" to first.value.toString())
        val actual = Triple(reply.text("status"), reply["notes"]?.jsonArray?.first()?.jsonPrimitive?.content, phoneOperations().map { it.id })

        // Check
        assertEquals(expected, actual)
    }
}
