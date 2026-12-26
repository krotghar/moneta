package app.moneta.sync.client

import app.cash.sqldelight.db.SqlDriver
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.NewOperation
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.tag.TagId
import app.moneta.core.model.tag.TagInput
import app.moneta.sync.client.codec.Codecs
import app.moneta.sync.client.engine.FieldRevisions
import app.moneta.sync.client.engine.Replica
import app.moneta.sync.client.engine.Stamps
import app.moneta.sync.client.store.SyncStore
import app.moneta.sync.protocol.Hlc
import app.moneta.sync.protocol.merge.EntityType
import app.moneta.sync.protocol.merge.FieldValue
import app.moneta.sync.protocol.merge.SyncRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid

private const val RUNS = 5
private const val STEPS = 30
private const val T0 = 1_900_000_000_000L
private const val MISSING_ACCOUNT = "00000000-0000-0000-0000-00000000dead"
private val day = LocalDate(2026, 12, 1)
private val everything = OperationFilter(from = LocalDate(1900, 1, 1))

/** The observed list against a direct reading, while a real [Replica] applies pulled records between local edits. */
class PulledOperationsTest {
    private val client = TestClient("pulled", T0)
    private val store = SyncStore(client.database.syncQueries)
    private val replica = Replica(
        client.database.syncQueries, client.get<SqlDriver>(), store, Stamps("device-a") { client.clock.millis }, FieldRevisions.CURRENT,
    ) { Uuid.random().toString() }
    private var revision = 0L

    @AfterTest
    fun tearDown() = client.close()

    private fun expense(account: AccountId, comment: String, tags: Set<TagId>, random: Random) = OperationInput(
        LocalDate.fromEpochDays(day.toEpochDays() + random.nextInt(4)),
        OperationDetails.Expense(account, random.nextLong(1, 900), null, null),
        comment,
        tags,
    )

    /** An operation of the server: a new one or a copy of [source] with some fields changed there. */
    private fun pulled(source: Operation, random: Random): SyncRecord {
        val local = client.database.transactionWithResult {
            Codecs.of(EntityType.OPERATION).read(client.database.syncQueries, source.id.value.toString())!!
        }
        val changes = mapOf(
            "comment" to JsonPrimitive("server ${random.nextInt(100)}"),
            "date" to JsonPrimitive("2026-12-0${random.nextInt(1, 6)}"),
            "deletedAt" to if (random.nextInt(4) == 0) JsonPrimitive(client.clock.millis) else JsonNull,
            "tagIds" to if (random.nextBoolean()) JsonArray(emptyList()) else local.fields.getValue("tagIds"),
            "outcomeAccountId" to if (random.nextInt(8) == 0) JsonPrimitive(MISSING_ACCOUNT) else local.fields.getValue("outcomeAccountId"),
        )
        val stamp = Hlc(client.clock.millis, 0, "device-b")
        return SyncRecord(
            EntityType.OPERATION,
            if (random.nextBoolean()) local.id else Uuid.fromLongs(random.nextLong(), random.nextLong()).toString(),
            (local.fields + changes).mapValues { FieldValue(it.value, stamp) },
            createdAt = local.createdAt - random.nextInt(3),
            authorId = local.authorId,
            revision = ++revision,
        )
    }

    private fun apply(records: List<SyncRecord>) = client.database.transaction {
        store.addInbox(records)
        replica.applyInbox(Uuid.NIL.toString(), client.clock.millis)
    }

    @Test
    fun `WHEN pulled batches come between local edits EXPECT the observed list equal to a direct reading`() = runBlocking {
        // Prepare
        val account = client.accounts.create(AccountInput("Card", AccountType.CARD, CurrencyCode("AMD"), true, false, 0, day, null))
        val tags = List(3) { client.tags.create(TagInput("tag $it", false)) }
        val seen = MutableStateFlow<List<Operation>>(emptyList())
        val watcher = launch(Dispatchers.Default) { client.operations.observeOperations().collect { seen.value = it } }

        repeat(RUNS) { run ->
            val random = Random(run)
            client.operations.createAll(List(20) { NewOperation(expense(account, "local", tags.toSet(), random), null, null, null) })
            repeat(STEPS) { step ->
                // Do
                client.clock.millis += random.nextInt(2)
                val live = client.operations.observeOperations(everything).first()
                when (random.nextInt(4)) {
                    0 -> live.randomOrNull(random)?.let { client.operations.delete(it.id) }
                    1 -> live.randomOrNull(random)?.let {
                        client.operations.update(it.id, expense(account, "edited", setOf(tags.random(random)), random))
                    }
                    else -> if (live.isNotEmpty()) apply(List(random.nextInt(1, 10)) { pulled(live.random(random), random) })
                }
                val expected = client.operations.observeOperations(everything).first()
                val actual = withTimeoutOrNull(5.seconds) { seen.first { it == expected } } ?: seen.value

                // Check
                assertEquals(expected, actual, "run $run, step $step")
            }
        }
        watcher.cancel()
    }

    @Test
    fun `WHEN device leaves the family EXPECT the observed list empty`() = runBlocking {
        // Prepare
        val account = client.accounts.create(AccountInput("Card", AccountType.CARD, CurrencyCode("AMD"), true, false, 0, day, null))
        client.operations.create(expense(account, "local", emptySet(), Random(0)))
        val seen = MutableStateFlow<List<Operation>?>(null)
        val watcher = launch(Dispatchers.Default) { client.operations.observeOperations().collect { seen.value = it } }
        seen.first { it?.size == 1 }
        val expected = emptyList<Operation>()

        // Do
        client.engine.signOut()
        val actual = withTimeoutOrNull(5.seconds) { seen.first { it == expected } } ?: seen.value
        watcher.cancel()

        // Check
        assertEquals(expected, actual)
    }
}
