package app.moneta.connector.tool

import app.moneta.connector.ConnectorPrincipal
import app.moneta.connector.replica.Replica
import app.moneta.core.analytics.AnalyticsService
import app.moneta.core.budget.BudgetService
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.model.common.AppCalendar
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.model.repository.TagRepository
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.todayIn
import org.koin.core.Koin
import java.util.UUID
import kotlin.time.Clock
import kotlin.uuid.Uuid
import kotlin.uuid.toKotlinUuid

/** Реплика участника глазами инструмента: репозитории и сервисы приложения. */
internal open class ToolContext(private val replica: Replica, private val clock: Clock) {
    val koin: Koin get() = replica.koin
    inline fun <reified T : Any> get(): T = koin.get()

    val accounts: AccountRepository get() = get()
    val categories: CategoryRepository get() = get()
    val payees: PayeeRepository get() = get()
    val tags: TagRepository get() = get()
    val operations: OperationRepository get() = get()
    val settings: SettingsRepository get() = get()
    val budget: BudgetService get() = get()
    val analytics: AnalyticsService get() = get()
    val goals: SavingsGoalRepository get() = get()
    val lookup: Lookup get() = Lookup(accounts, categories, payees, tags, goals)

    /** Прямой запрос к базе реплики (например, найти запись вместе с удалёнными для [WriteContext.createOnce]). */
    suspend fun <T> query(block: MonetaDatabase.() -> T): T =
        withContext(get<DatabasePlatform>().dispatcher) { get<MonetaDatabase>().block() }

    /** Сегодня по календарю приложения, а не по часам сервера. */
    fun today(): LocalDate = clock.todayIn(AppCalendar.timeZone)

    fun authorName(id: AuthorId): String? = replica.memberName(id.value.toString())?.let(::cleanText)
}

/** [id] — id созданной или найденной записи; [value] — результат `create`, `null` при повторе. */
internal class Created<T>(val id: Uuid, val value: T?, val repeated: Boolean)

/** Контекст изменяющего инструмента. */
internal class WriteContext(
    private val replica: Replica,
    clock: Clock,
    private val principal: ConnectorPrincipal,
    val tool: String,
    private val requestId: String,
) : ToolContext(replica, clock) {

    var repeated = false
        private set

    /** Звался ли [createOnce]: только тогда повтор неподтверждённой записи не даёт дубля. */
    var createdOnce = false
        private set

    /**
     * Id записи выводится из участника, инструмента и request_id: если запись с ним уже есть (даже удалённая),
     * [create] не вызывается, а ответ получает `repeated: true`. [create] должен первым `newId()` создать саму запись:
     * получателя и метки заводить до вызова. Ответ строить по записи из базы, а не по параметрам.
     */
    suspend fun <T> createOnce(exists: suspend (Uuid) -> Boolean, create: suspend () -> T): Created<T> {
        createdOnce = true
        val id = UUID.nameUUIDFromBytes("${principal.memberId}|$tool|$requestId".toByteArray()).toKotlinUuid()
        if (exists(id)) {
            repeated = true
            return Created(id, null, true)
        }
        return Created(id, replica.ids.withNext(id) { create() }, false)
    }
}
