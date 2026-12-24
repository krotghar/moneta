package app.moneta.connector.operations

import app.moneta.connector.AMD
import app.moneta.connector.ConnectorPrincipal
import app.moneta.connector.FakeBackend
import app.moneta.connector.Harness
import app.moneta.connector.Reply
import app.moneta.connector.START_DATE
import app.moneta.connector.TestClock
import app.moneta.connector.accountInput
import app.moneta.connector.connectorTools
import app.moneta.connector.principal
import app.moneta.connector.replica.Replicas
import app.moneta.connector.reply
import app.moneta.connector.tool.REQUEST_ID
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.tag.TagId
import app.moneta.sync.protocol.api.OfficialRateDto
import app.moneta.sync.protocol.api.OfficialRateSource
import app.moneta.sync.protocol.merge.EntityType
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.koin.core.Koin
import java.util.UUID
import kotlin.properties.Delegates.notNull
import kotlin.uuid.Uuid

internal val USD = CurrencyCode("USD")

/** «Сегодня» часов [TestClock] по Еревану. */
internal val TODAY = LocalDate(2030, 3, 17)
internal val TOMORROW = LocalDate(2030, 3, 18)
internal val YESTERDAY = LocalDate(2030, 3, 16)
internal const val DAY_MILLIS = 24 * 60 * 60 * 1000L

internal fun plannedNote(date: LocalDate) =
    "Запланировано на $date: до «Провести» в приложении операции нет в остатках и бюджете. Меток (и «ai») у неё нет. " +
        "Она видна в list_recurring (one_time): перенести — update_operation, отменить — delete_operation"

/** Первая заметка повтора, который нашёл операцию по `request_id`; [what] — дата и сумма найденной. */
internal fun savedBeforeNote(what: String = "") =
    "Операция по этому request_id уже записана$what, второй раз не записана. Если это повтор того же вызова — всё в порядке, " +
        "больше ничего не делай. Новый request_id нужен, только если пользователь просил другую операцию"

private const val RATE_SCALE = 10_000_000_000

/** Семья со счетами и категориями, коннектор Алисы и телефон той же семьи. */
internal class TestFamily {
    val clock = TestClock()
    val backend = FakeBackend(clock)
    val alice = principal()
    val bob = ConnectorPrincipal(alice.familyId, UUID.randomUUID(), UUID.randomUUID())
    var harness = Harness(clock, backend)
        private set
    private var requests = 0

    var card: AccountId by notNull()
    var cash: AccountId by notNull()
    var dollars: AccountId by notNull()
    var deposit: AccountId by notNull()
    var oldAccount: AccountId by notNull()
    var food: CategoryId by notNull()
    var cafe: CategoryId by notNull()
    var taxi: CategoryId by notNull()
    var salary: CategoryId by notNull()
    var oldCategory: CategoryId by notNull()

    suspend fun setUp() {
        backend.rates[alice.familyId] = listOf(rate(LocalDate(2030, 3, 10), "USD", 400))
        onPhone { koin ->
            koin.get<SettingsRepository>().setMainCurrency(AMD)
            koin.get<SettingsRepository>().setBudgetStartMonth(YearMonth(2030, 1))
            val accounts = koin.get<AccountRepository>()
            card = accounts.create(accountInput("Карта", 10_000_000))
            cash = accounts.create(accountInput("Наличные", 0))
            dollars = accounts.create(accountInput("Доллары", 100_000, USD))
            deposit = accounts.create(offBudget("Вклад"))
            oldAccount = accounts.create(accountInput("Старый счёт", 0, archived = true))
            food = category(koin, "Еда")
            cafe = category(koin, "Кафе", food)
            taxi = category(koin, "Такси")
            salary = category(koin, "Зарплата", kind = CategoryKind.INCOME)
            oldCategory = category(koin, "Старая категория", archived = true)
        }
    }

    fun rate(date: LocalDate, currency: String, perUnit: Long) =
        OfficialRateDto(date.toString(), currency, perUnit * RATE_SCALE, OfficialRateSource.CBA, clock.millis)

    fun offBudget(name: String, currency: CurrencyCode = AMD) =
        AccountInput(name, AccountType.DEPOSIT, currency, inBudget = false, archived = false, 0, START_DATE, loanTerms = null)

    suspend fun category(
        koin: Koin,
        name: String,
        parent: CategoryId? = null,
        kind: CategoryKind = CategoryKind.EXPENSE,
        archived: Boolean = false,
    ) = koin.get<CategoryRepository>().create(CategoryInput(parent, name, kind, archived, color = null, icon = null))

    suspend fun close() = harness.replicas.close()

    /** Новые реплики и журнал повторов над тем же сервером. */
    suspend fun restart() {
        harness.replicas.close()
        harness = Harness(clock, backend)
    }

    /** Значения — строка, число, флаг, список или `null`; у записи `request_id` добавляется сам, если не задан. */
    suspend fun call(tool: String, vararg args: Pair<String, Any?>, by: ConnectorPrincipal = alice): Reply {
        val target = connectorTools.single { it.definition.name == tool }
        val values = args.associate { (name, value) -> name to json(value) }
        val requestId = if (target.writes) mapOf(REQUEST_ID to JsonPrimitive("request-${1000 + requests++}")) else emptyMap()
        return harness.runner.call(by, target, JsonObject(requestId + values)).reply()
    }

    suspend fun add(vararg args: Pair<String, Any?>) = call("add_operation", *args)

    suspend fun update(id: String, vararg args: Pair<String, Any?>) = call("update_operation", "id" to id, *args)

    suspend fun delete(id: String) = call("delete_operation", "id" to id)

    suspend fun restore(id: String) = call("restore_operation", "id" to id)

    /** Id простого расхода, записанного коннектором. */
    suspend fun expense(vararg args: Pair<String, Any?>): String {
        val defaults = mapOf<String, Any?>("kind" to "expense", "account" to "Карта", "amount" to "100")
        return add(*(defaults + args).toList().toTypedArray()).also { check(!it.isError) { it.text } }.id
    }

    /** Выполняет [block] на другом устройстве семьи и синкает его. */
    suspend fun <T> onPhone(block: suspend (Koin) -> T): T {
        val phone = Replicas(backend, clock)
        try {
            return phone.use(ConnectorPrincipal(alice.familyId, alice.memberId, UUID.randomUUID())) { replica ->
                replica.refresh()
                block(replica.koin).also { replica.send() }
            }
        } finally {
            phone.close()
        }
    }

    suspend fun operations(): List<Operation> = onPhone { it.get<OperationRepository>().observeOperations().first() }

    suspend fun operation(id: String): Operation? =
        onPhone { it.get<OperationRepository>().observeOperation(OperationId(Uuid.parse(id))).first() }

    suspend fun rules(): List<RecurringOperation> =
        onPhone { it.get<RecurringOperationRepository>().observeRecurringOperations().first() }

    /** Имена живых меток семьи. */
    suspend fun tags(): List<String> = onPhone { koin -> koin.get<TagRepository>().observeTags().first().map { it.name }.sorted() }

    suspend fun payees(): List<String> = onPhone { koin -> koin.get<PayeeRepository>().observePayees().first().map { it.name }.sorted() }

    suspend fun addPayee(name: String): PayeeId = onPhone { it.get<PayeeRepository>().create(name) }

    suspend fun addOnPhone(
        details: OperationDetails,
        date: LocalDate = TODAY,
        comment: String? = null,
        tagIds: Set<TagId> = emptySet(),
    ): String = onPhone { it.get<OperationRepository>().create(OperationInput(date, details, comment, tagIds)) }.value.toString()

    /** Записи операций на сервере вместе с удалёнными. */
    fun operationRecords(): Int = backend.records(alice.familyId, EntityType.OPERATION).size

    /** Записи и ревизии сервера: пока ничего не отправлено, снимок тот же. */
    fun serverState(): Set<Pair<String, Long?>> =
        EntityType.entries.flatMap { backend.records(alice.familyId, it) }.map { it.id to it.revision }.toSet()

    /** Сервер принял следующую запись, но ответ до коннектора не дошёл. */
    fun loseNextAnswer() {
        backend.afterPush = {
            backend.afterPush = {}
            error("answer lost")
        }
    }
}

internal fun json(value: Any?): JsonElement = when (value) {
    null -> JsonNull
    is Boolean -> JsonPrimitive(value)
    is Number -> JsonPrimitive(value)
    is List<*> -> JsonArray(value.map(::json))
    else -> JsonPrimitive(value.toString())
}

internal fun parse(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

internal fun JsonObject.text(name: String): String? = get(name)?.jsonPrimitive?.contentOrNull

internal fun Reply.text(name: String): String? = json.text(name)

internal val Reply.id: String get() = text("id")!!

internal fun Reply.notes(): List<String> = json["notes"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()

internal fun Reply.strings(name: String): List<String> = json[name]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()

internal fun Reply.list(name: String): List<JsonObject> = json.getValue(name).jsonArray.map { it.jsonObject }

/** Id найденных операций по порядку. */
internal fun Reply.found(): List<String> = list("operations").map { it.text("id")!! }

internal fun Reply.budget(name: String): String? = json["budget"]?.jsonObject?.text(name)

internal fun Reply.changed(): JsonObject = json.getValue("changed").jsonObject
