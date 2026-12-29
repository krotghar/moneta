package app.moneta.sync.client

import app.cash.sqldelight.db.SqlDriver
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.budget.AllocationChange
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.repository.BudgetRepository
import app.moneta.sync.client.api.SyncApi
import app.moneta.sync.client.api.SyncNetworkException
import app.moneta.sync.client.engine.FieldRevisions
import app.moneta.sync.client.engine.Replica
import app.moneta.sync.client.engine.Stamps
import app.moneta.sync.client.store.SyncLocal
import app.moneta.sync.client.store.SyncStore
import app.moneta.sync.protocol.api.PullResponse
import app.moneta.sync.protocol.api.PushRequest
import app.moneta.sync.protocol.api.PushResponse
import app.moneta.sync.protocol.merge.EntityType
import app.moneta.sync.protocol.merge.SyncRecord
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.IOException

private val AMD = CurrencyCode("AMD")
private val day = LocalDate(2026, 12, 1)
/** Two exchanges with the server never happen in one millisecond, and the limit of the server is exact to it. */
private const val EXCHANGE = 20L
private val month = YearMonth(2026, 12)

/** Keeps what was sent and asked for; loses answers and pages on demand. */
internal class SpyApi(private val delegate: SyncApi) : SyncApi by delegate {
    val sent = mutableListOf<SyncRecord>()
    val pulledAfter = mutableListOf<Long>()
    var loseAnswer = false
    var loseRequest = false
    var beforePush: suspend () -> Unit = {}
    var pageSize: Int? = null

    /** Pages still answered before one is lost. */
    var pagesUntilLoss: Int? = null

    override suspend fun push(server: String, token: String, request: PushRequest): PushResponse {
        beforePush.also { beforePush = {} }()
        sent += request.records
        if (loseRequest.also { loseRequest = false }) throw SyncNetworkException(IOException("Request lost"))
        val response = delegate.push(server, token, request)
        if (loseAnswer.also { loseAnswer = false }) throw SyncNetworkException(IOException("Answer lost"))
        return response
    }

    override suspend fun pull(server: String, token: String, after: Long, limit: Int): PullResponse {
        if (pagesUntilLoss == 0) {
            pagesUntilLoss = null
            throw SyncNetworkException(IOException("Page lost"))
        }
        pagesUntilLoss = pagesUntilLoss?.minus(1)
        pulledAfter += after
        return delegate.pull(server, token, after, pageSize ?: limit)
    }
}

/** Two devices of a family and a server, each with its own clock: the clock of [phone] is the one that gets skewed. */
internal class SkewedFamily : AutoCloseable {
    private val real = MutableClock(1_798_000_000_000)
    val server = TestServer(clock = real)
    val phone = TestClient("phone", real.millis, wrapApi = ::SpyApi)
    // A lock of its own, as on another device: it may sync in the middle of a cycle of the phone.
    val tablet = TestClient("tablet", real.millis, lock = Mutex(), wrapApi = ::SpyApi)
    private val oldStamps by lazy { Stamps(phone.database.transactionWithResult { SyncLocal(phone.database.syncQueries).deviceId }!!) { phone.clock.millis } }
    lateinit var ids: Ids
        private set

    data class Ids(val account: AccountId, val category: CategoryId, val operation: OperationId)

    val now: Long get() = real.millis

    suspend fun setUp() {
        val account = tablet.accounts.create(card)
        val category = tablet.categories.create(CategoryInput(null, "Food", CategoryKind.EXPENSE, false, null, null))
        val operation = tablet.operations.create(OperationInput(day, OperationDetails.Expense(account, 1_000, category, null), "lunch", emptySet()))
        ids = Ids(account, category, operation)
        tablet.allocate(1_000)
        tablet.engine.createFamily(server.url, server.secret, "Family", "Owner", "Tablet")
        phone.engine.join(server.url, tablet.engine.createInvite().code, "Member", "Phone")
        pass(1)
        sync(tablet, phone)
        pass(1)
    }

    /** Time passes for everybody. */
    fun pass(minutes: Int) = passMillis(minutes * 60_000L)

    private fun passMillis(millis: Long) = listOf(real, phone.clock, tablet.clock).forEach { it.millis += millis }

    fun TestClient.skew(minutes: Int) {
        clock.millis = real.millis + minutes * 60_000L
    }

    suspend fun sync(vararg devices: TestClient) = devices.forEach { it.engine.sync() }

    /** [sync] that takes time. */
    suspend fun exchange(device: TestClient) {
        sync(device)
        passMillis(EXCHANGE)
    }

    /**
     * A cycle of the phone as in the versions up to 1.3.1: stamps go as they are, and what was answered is taken for what the
     * server has.
     */
    suspend fun oldCycle(answered: Boolean) {
        val store = SyncStore(phone.database.syncQueries)
        val local = SyncLocal(phone.database.syncQueries)
        val replica = Replica(phone.database.syncQueries, phone.get<SqlDriver>(), store, oldStamps, FieldRevisions.CURRENT) { error("No new ids") }
        val token = phone.tokens.read()!!
        suspend fun pull() {
            val page = tablet.api.pull(server.url, token, phone.database.transactionWithResult { local.cursor }, 1_000)
            phone.database.transaction {
                store.addInbox(page.records)
                local.cursor = page.after
                replica.applyInbox(local.memberId.orEmpty(), phone.clock.millis)
            }
        }
        pull()
        passMillis(EXCHANGE)
        val batch = phone.database.transactionWithResult { replica.pushBatch(null) }
        if (batch.isEmpty()) return
        val rejected = tablet.api.push(server.url, token, PushRequest(batch)).rejected.map { it.type to it.id }.toSet()
        passMillis(EXCHANGE)
        if (!answered) return
        phone.database.transaction { replica.acknowledge(batch, rejected) }
        pull()
    }

    /** Ordinary cycles of both devices, time going on. */
    suspend fun settle() = repeat(3) {
        pass(5)
        sync(tablet, phone)
    }

    val TestClient.spy: SpyApi get() = api as SpyApi

    /** The device as an update from a version up to 1.3.1 finds it: the repair is ahead. */
    fun TestClient.updateFromOld() {
        database.transaction {
            val local = SyncLocal(database.syncQueries)
            local.pullScope = local.pullScope!!.replace(":s1", "")
            local.repairLeft = null
        }
        spy.sent.clear()
        spy.pulledAfter.clear()
    }

    suspend fun TestClient.edit(change: (OperationInput) -> OperationInput) {
        val current = operations.observeOperation(ids.operation).first()!!
        operations.update(ids.operation, change(OperationInput(current.date, current.details, current.comment, current.tagIds)))
    }

    suspend fun TestClient.pay(amount: Long) = edit { it.copy(details = OperationDetails.Expense(ids.account, amount, ids.category, null)) }

    suspend fun TestClient.allocate(amount: Long) =
        get<BudgetRepository>().setAllocations(listOf(AllocationChange(ids.category, month, Money(amount, AMD))))

    /** `null` — deleted. */
    suspend fun TestClient.details(): OperationDetails? = operations.observeOperation(ids.operation).first()?.details

    suspend fun TestClient.amount(): Long? = (details() as? OperationDetails.Expense)?.amountMinor

    fun TestClient.allocated(): Long? =
        syncedState().single { it.type == EntityType.BUDGET_ALLOCATION }.fields.getValue("amount").let { (it as JsonPrimitive).longOrNull }

    /** What the phone, the tablet and a device that joins now show. */
    suspend fun <T> everywhere(read: suspend TestClient.() -> T): List<T> = TestClient("fresh", now).use { fresh ->
        fresh.engine.join(server.url, tablet.engine.createInvite().code, "Third", "New")
        listOf(phone, tablet, fresh).map { it.read() }
    }

    suspend fun onServer(type: EntityType, id: String): SyncRecord =
        tablet.api.pull(server.url, tablet.tokens.read()!!, 0, 1_000).records.single { it.type == type && it.id == id }

    override fun close() {
        phone.close()
        tablet.close()
        server.close()
    }

    companion object {
        val card = AccountInput("Card", AccountType.CARD, AMD, true, false, 0, day, null)
    }
}
