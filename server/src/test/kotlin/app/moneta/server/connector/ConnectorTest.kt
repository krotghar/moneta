package app.moneta.server.connector

import app.moneta.connector.ConnectorPrincipal
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.sync.protocol.api.SyncPaths
import app.moneta.server.CONNECTOR_URL
import app.moneta.server.bearer
import app.moneta.server.connectClaude
import app.moneta.server.connectGemini
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.modelcontextprotocol.kotlin.sdk.ExperimentalMcpApi
import io.modelcontextprotocol.kotlin.sdk.client.Client
import io.modelcontextprotocol.kotlin.sdk.client.ClientOptions
import io.modelcontextprotocol.kotlin.sdk.client.VersionNegotiationMode
import io.modelcontextprotocol.kotlin.sdk.client.mcpStreamableHttp
import io.modelcontextprotocol.kotlin.sdk.client.mcpStreamableHttpTransport
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.plus
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URI
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val REVOKED = "Доступ отозван в приложении. Подключите moneta заново."
private const val LIST = """{"jsonrpc":"2.0","id":1,"method":"tools/list"}"""

private fun CallToolResult.text() = (content.single() as TextContent).text

private fun CallToolResult.json(): JsonObject = Json.parseToJsonElement(text()).jsonObject

private fun CallToolResult.column(list: String, key: String, value: String): Map<String, String> =
    json().getValue(list).jsonArray.associate {
        it.jsonObject.getValue(key).jsonPrimitive.content to it.jsonObject.getValue(value).jsonPrimitive.content
    }

private fun CallToolResult.balances() = column("accounts", "name", "balance")

class ConnectorTest {
    private val resources = mutableListOf<AutoCloseable>()
    private val server by lazy { ConnectorServer().also { resources += it } }

    private fun phone(of: ConnectorServer = server) = Phone(of).also { resources += it }

    @AfterTest
    fun tearDown() = resources.asReversed().forEach { it.close() }

    private suspend fun client(token: String): Client =
        server.http.mcpStreamableHttp(server.mcpUrl) { header(HttpHeaders.Authorization, "Bearer $token") }

    private suspend fun listAccounts(client: Client): CallToolResult =
        client.callTool("list_accounts", mapOf("include_archived" to true))

    /** Несколько валют, перевод, долг, удалённая и будущая операции, архивный счёт. */
    private suspend fun seed(phone: Phone) {
        phone.createFamily()
        val card = phone.account("Карта", 1_000_000)
        val dollars = phone.account("Доллары", 50_000, "USD")
        phone.account("Старый", 700, archived = true)
        val operations = phone.get<OperationRepository>()
        suspend fun add(details: OperationDetails, days: Int = 0) =
            operations.create(OperationInput(phone.today.plus(DatePeriod(days = days)), details, null, emptySet()))
        add(OperationDetails.Expense(card, 1_250, null, null))
        add(OperationDetails.Transfer(card, 40_000, dollars, 100, null))
        val friend = phone.get<PayeeRepository>().create("Friend")
        add(OperationDetails.Debt(card, 3_000, DebtDirection.GIVEN, friend))
        operations.delete(add(OperationDetails.Expense(card, 999, null, null)))
        add(OperationDetails.Expense(card, 555, null, null), days = 1)
        phone.sync()
    }

    @Test
    fun `WHEN the official client connects EXPECT the read tools listed`() = runBlocking {
        // Prepare
        val phone = phone()
        phone.createFamily()
        val client = client(server.connect(phone).second)
        val expected = mapOf("list_accounts" to true, "list_categories" to true)

        // Do
        val actual = client.listTools().tools.filter { it.name in expected }.associate { it.name to it.annotations?.readOnlyHint }
        client.close()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN accounts are listed EXPECT the balances the app computes`() = runBlocking {
        // Prepare
        val phone = phone()
        seed(phone)
        val client = client(server.connect(phone).second)
        val expected = phone.balances()

        // Do
        val actual = listAccounts(client).balances()
        client.close()

        // Check
        assertEquals(expected, actual)
    }

    @OptIn(ExperimentalMcpApi::class)
    @Test
    fun `WHEN the client negotiates the new protocol revision EXPECT the same balances`() = runBlocking {
        // Prepare
        val phone = phone()
        seed(phone)
        val token = server.connect(phone).second
        val client = Client(Implementation("test", "1"), ClientOptions(versionNegotiation = VersionNegotiationMode.Auto))
        client.connect(server.http.mcpStreamableHttpTransport(server.mcpUrl) { header(HttpHeaders.Authorization, "Bearer $token") })
        val expected = phone.balances()

        // Do
        val actual = listAccounts(client).balances()
        client.close()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the phone edits after a call EXPECT the next call to see it`() = runBlocking {
        // Prepare
        val phone = phone()
        seed(phone)
        val client = client(server.connect(phone).second)
        listAccounts(client)
        val card = phone.balances()
        phone.account("Новый", 4_200)
        phone.sync()
        val expected = card + ("Новый" to "42.00 AMD")

        // Do
        val actual = listAccounts(client).balances()
        client.close()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two families call in turns and at once EXPECT each to see only its own data`() = runBlocking(Dispatchers.Default) {
        // Prepare
        val phones = listOf(1_000L, 9_000L).map { amount ->
            phone().also { phone ->
                phone.createFamily()
                val card: AccountId = phone.account("Карта", amount * 100)
                phone.account("Наличные", amount)
                val food = phone.get<CategoryRepository>().create(
                    CategoryInput(null, "Продукты", CategoryKind.EXPENSE, archived = false, color = null, icon = null),
                )
                phone.get<OperationRepository>()
                    .create(OperationInput(phone.today, OperationDetails.Expense(card, amount, food, null), null, emptySet()))
                phone.sync()
            }
        }
        val clients = phones.map { client(server.connect(it).second) }
        val own = phones.map { phone ->
            val categories = phone.get<CategoryRepository>().observeCategories().first().filterNot { it.isSystem }
            phone.balances() to categories.associate { it.id.value.toString() to it.name }
        }
        val expected = List(10) { own }.flatten()

        // Do
        val actual = List(10) {
            clients.map { client ->
                async {
                    listAccounts(client).balances() to
                        client.callTool("list_categories", emptyMap()).column("categories", "id", "name")
                }
            }
        }.flatten().awaitAll()
        clients.forEach { it.close() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a principal names a family it does not belong to EXPECT refusal`() = runBlocking {
        // Prepare
        val phone = phone()
        phone.createFamily()
        phone.account("Карта", 100)
        phone.sync()
        val other = phone()
        other.createFamily("Other")
        val mine = server.connect(phone).first
        val theirs = server.connect(other).first
        val forged = ConnectorPrincipal(
            UUID.fromString(mine.familyId), UUID.fromString(theirs.memberId), UUID.fromString(theirs.deviceId),
        )
        val client = client(server.verifier!!.issue(forged))
        val expected = true to REVOKED

        // Do
        val result = listAccounts(client)
        val actual = (result.isError == true) to result.text()
        client.close()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the device is revoked EXPECT the next call refused`() = runBlocking {
        // Prepare
        val phone = phone()
        seed(phone)
        val (session, token) = server.connect(phone)
        val client = client(token)
        listAccounts(client)
        phone.engine.revokeDevice(session.deviceId)
        val expected = true to REVOKED

        // Do
        val result = listAccounts(client)
        val actual = (result.isError == true) to result.text()
        client.close()

        // Check
        assertEquals(expected, actual)
    }

    private suspend fun post(token: String?, host: String? = null, to: ConnectorServer = server) = to.http.post(to.mcpUrl) {
        if (token != null) bearer(token)
        if (host != null) header(HttpHeaders.Host, host)
        header(HttpHeaders.Accept, "application/json, text/event-stream")
        contentType(ContentType.Application.Json)
        setBody(LIST.toByteArray())
    }

    @Test
    fun `WHEN there is no token or a wrong one EXPECT 401 pointing to the resource metadata`() = runBlocking {
        // Prepare
        val metadata = "Bearer resource_metadata=\"${server.verifier!!.resourceMetadataUrl}\""
        val expected = listOf<Any?>(401, metadata, 401, "$metadata, error=\"invalid_token\"")

        // Do
        val missing = post(null)
        val wrong = post("wrong")
        val actual = listOf<Any?>(
            missing.status.value, missing.headers[HttpHeaders.WWWAuthenticate],
            wrong.status.value, wrong.headers[HttpHeaders.WWWAuthenticate],
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the Host header is foreign EXPECT 403 with a token and 401 without`() = runBlocking {
        // Prepare
        val phone = phone()
        phone.createFamily()
        val token = server.connect(phone).second
        val expected = listOf(200, 403, 401)

        // Do
        val actual = listOf(
            post(token).status.value, post(token, "evil.example.com").status.value, post(null, "evil.example.com").status.value,
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the connector address is local EXPECT the Host with any port accepted`() = runBlocking {
        // Prepare
        val local = ConnectorServer("http://localhost:8080/mcp").also { resources += it }
        val phone = phone(local)
        phone.createFamily()
        val token = local.connect(phone).second
        val expected = 200

        // Do
        val actual = post(token, "localhost:12345", local).status.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the endpoint is read with GET EXPECT 405`() = runBlocking {
        // Prepare
        val phone = phone()
        phone.createFamily()
        val token = server.connect(phone).second
        val expected = 405

        // Do
        val actual = server.http.get(server.mcpUrl) { bearer(token) }.status.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the connector is off EXPECT 404`() = runBlocking {
        // Prepare
        val off = ConnectorServer(connectorUrl = "").also { resources += it }
        val expected = 404

        // Do
        val actual = post("token", to = off).status.value

        // Check
        assertEquals(expected, actual)
    }

    /** Адрес коннектора — из настройки, а не порт теста: его и называет Claude в `Host`, как за прокси. */
    @Test
    fun `WHEN Claude signs in with a code from the phone EXPECT the balances of the app and 401 after the revocation`() = runBlocking {
        // Prepare
        val real = ConnectorServer(connectorUrl = CONNECTOR_URL, verifier = null).also { resources += it }
        val phone = phone(real)
        seed(phone)
        val token = real.http.connectClaude(phone.tokens.read()!!).tokens.access
        val host = URI(CONNECTOR_URL).host
        val client = real.http.mcpStreamableHttp(real.mcpUrl) {
            header(HttpHeaders.Authorization, "Bearer $token")
            header(HttpHeaders.Host, host)
        }
        val expected = listOf<Any>(phone.balances(), 401)

        // Do
        val balances = listAccounts(client).balances()
        phone.engine.refreshFamily()
        val claude = phone.engine.family.value!!.devices.single { it.kind == "ai" }
        phone.engine.revokeDevice(claude.id)
        val actual = listOf<Any>(balances, post(token, host, real).status.value)
        client.close()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Claude and Gemini list the tools EXPECT every writing one to ask for confirmation only in Gemini`() = runBlocking {
        // Prepare
        val real = ConnectorServer(connectorUrl = CONNECTOR_URL, verifier = null).also { resources += it }
        val phone = phone(real)
        phone.createFamily()
        val owner = phone.tokens.read()!!
        val tokens = listOf(
            real.http.connectClaude(owner).tokens.access,
            real.http.connectGemini(owner, "https://oauth-redirect.googleusercontent.com/r/user_bound_custom-mcp-1-sync_example_com"),
            real.http.connectGemini(owner, "http://localhost:40123/oauth/callback"),
        )

        // Do
        val lists = tokens.map { token ->
            val client = real.http.mcpStreamableHttp(real.mcpUrl) {
                header(HttpHeaders.Authorization, "Bearer $token")
                header(HttpHeaders.Host, URI(CONNECTOR_URL).host)
            }
            client.listTools().tools.also { client.close() }
        }
        val actual = lists.map { tools ->
            val writing = tools.filter { it.annotations?.readOnlyHint == false }
            Triple(tools.map { it.name to it.description } == lists.first().map { it.name to it.description }, writing.size, writing.all { it.annotations?.destructiveHint == true })
        }

        // Check
        val writing = 13
        val expected = listOf(Triple(true, writing, false), Triple(true, writing, true), Triple(true, writing, true))
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the connector is on EXPECT the sync API to answer as before`() = runBlocking {
        // Prepare
        val phone = phone()
        phone.createFamily()
        val session = server.connect(phone).first
        val expected = listOf<Any>(200, """{"status":"ok"}""", 200, 401)

        // Do
        val health = server.http.get(server.url + SyncPaths.HEALTH)
        val family = server.http.get(server.url + SyncPaths.FAMILY) { bearer(session.token) }
        val anonymous = server.http.get(server.url + SyncPaths.FAMILY)
        val actual = listOf<Any>(health.status.value, health.bodyAsText(), family.status.value, anonymous.status.value)

        // Check
        assertEquals(expected, actual)
    }
}
