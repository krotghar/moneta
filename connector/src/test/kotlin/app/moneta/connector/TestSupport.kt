package app.moneta.connector

import app.moneta.connector.accounts.accountTools
import app.moneta.connector.replica.Replicas
import app.moneta.connector.tool.ConnectorTool
import app.moneta.connector.tool.ReplayGuard
import app.moneta.connector.tool.ToolRunner
import app.moneta.connector.tool.WriteContext
import app.moneta.connector.tool.money
import app.moneta.connector.tool.writeTool
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.sync.protocol.merge.EntityType
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.koin.core.Koin
import java.util.UUID
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class TestClock(@Volatile var millis: Long = 1_900_000_000_000L) : Clock {
    override fun now(): Instant = Instant.fromEpochMilliseconds(millis)
}

fun principal(familyId: UUID = UUID.randomUUID()) = ConnectorPrincipal(familyId, UUID.randomUUID(), UUID.randomUUID())

val AMD = CurrencyCode("AMD")
val START_DATE = LocalDate(2030, 1, 1)

fun accountInput(name: String, startBalanceMinor: Long, currency: CurrencyCode = AMD, archived: Boolean = false) =
    AccountInput(name, AccountType.CASH, currency, inBudget = true, archived = archived, startBalanceMinor, START_DATE, loanTerms = null)

/** Ответ инструмента: текст и признак ошибки. */
data class Reply(val text: String, val isError: Boolean) {
    val json: JsonObject get() = Json.parseToJsonElement(text).jsonObject
}

fun CallToolResult.reply() = Reply((content.single() as TextContent).text, isError == true)

/** Имя → остаток из ответа `list_accounts`. */
fun Reply.balances(): Map<String, String> = (json.getValue("accounts") as JsonArray).jsonArray.associate {
    it.jsonObject.getValue("name").jsonPrimitive.content to it.jsonObject.getValue("balance").jsonPrimitive.content
}

/** Расход по `request_id`; [after] выполняется после локальной записи, до отправки. */
internal fun expenseTool(after: suspend WriteContext.() -> Unit = {}): ConnectorTool = writeTool(
    name = "add_expense",
    title = "Расход",
    description = "Тестовый расход",
    destructive = false,
    input = {
        text("account", "Счёт", required = true)
        amount("amount", "Сумма", required = true)
    },
) { args ->
    val account = lookup.account(args.requireText("account")).orFail()
    val amount = args.requireAmount("amount", account.currency)
    val created = createOnce(
        exists = { id -> query { operationQueries.selectByIdIncludingDeleted(id.toString()).executeAsOneOrNull() != null } },
    ) {
        operations.create(OperationInput(today(), OperationDetails.Expense(account.id, amount.amountMinor, null, null), null, emptySet()))
    }
    after()
    val row = query { operationQueries.selectByIdIncludingDeleted(created.id.toString()).executeAsOne() }
    buildJsonObject {
        put("id", row.id)
        put("amount", money(Money(row.outcome_amount!!, account.currency)))
        put("deleted", row.deleted_at != null)
    }
}

/** Правка существующего без `createOnce`: прибавляет [amount] к начальному остатку счёта. */
internal fun topUpTool(after: suspend WriteContext.() -> Unit = {}): ConnectorTool = writeTool(
    name = "top_up",
    title = "Пополнение",
    description = "Тестовая правка",
    destructive = true,
    input = {
        text("account", "Счёт", required = true)
        amount("amount", "Сумма", required = true)
    },
) { args ->
    val account = lookup.account(args.requireText("account")).orFail()
    val amount = args.requireAmount("amount", account.currency)
    val total = account.startBalance + amount
    accounts.update(
        account.id,
        AccountInput(
            account.name, account.type, account.currency, account.inBudget, account.archived, total.amountMinor, account.startDate,
            account.loanTerms,
        ),
    )
    after()
    buildJsonObject { put("balance", money(total)) }
}

/** Две записи за один вызов: для частичного отказа. */
internal fun twoExpensesTool(): ConnectorTool = writeTool(
    name = "add_two",
    title = "Два расхода",
    description = "Тестовая пара расходов",
    destructive = false,
    input = { text("account", "Счёт", required = true) },
) { args ->
    val account = lookup.account(args.requireText("account")).orFail()
    val created = createOnce(
        exists = { id -> query { operationQueries.selectByIdIncludingDeleted(id.toString()).executeAsOneOrNull() != null } },
    ) {
        listOf(100L, 200L).forEach {
            operations.create(OperationInput(today(), OperationDetails.Expense(account.id, it, null, null), null, emptySet()))
        }
    }
    buildJsonObject { put("id", created.id.toString()) }
}

/** Пул, журнал повторов и исполнитель вызовов над [backend]; новый экземпляр — как после перезапуска сервера. */
class Harness(val clock: TestClock = TestClock(), val backend: FakeBackend = FakeBackend(clock), timeout: Duration = 120.seconds) {
    internal val replicas = Replicas(backend, clock)
    internal val replay = ReplayGuard(clock)
    internal val runner = ToolRunner(replicas, replay, clock, timeout)

    internal suspend fun call(principal: ConnectorPrincipal, tool: ConnectorTool, vararg args: Pair<String, String>): Reply =
        runner.call(principal, tool, JsonObject(args.associate { it.first to JsonPrimitive(it.second) })).reply()

    suspend fun listAccounts(principal: ConnectorPrincipal): Reply = call(principal, accountTools.single())

    /** Заполняет семью с другого устройства настоящим синком. */
    suspend fun seed(principal: ConnectorPrincipal, block: suspend (Koin) -> Unit) {
        val other = Replicas(backend, clock)
        other.use(ConnectorPrincipal(principal.familyId, principal.memberId, UUID.randomUUID())) {
            it.refresh()
            block(it.koin)
            it.send()
        }
        other.close()
    }

    suspend fun seedAccount(principal: ConnectorPrincipal, name: String = "Кошелёк", startBalanceMinor: Long = 100_000) =
        seed(principal) { it.get<AccountRepository>().create(accountInput(name, startBalanceMinor)) }

    fun operationCount(principal: ConnectorPrincipal): Int = backend.records(principal.familyId, EntityType.OPERATION).size

    suspend fun deleteOperation(principal: ConnectorPrincipal) = seed(principal) { koin ->
        val operations = koin.get<OperationRepository>()
        operations.delete(OperationId(operations.observeOperations().first().single().id.value))
    }
}
