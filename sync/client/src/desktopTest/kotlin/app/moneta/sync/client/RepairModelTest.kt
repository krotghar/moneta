package app.moneta.sync.client

import app.cash.sqldelight.db.SqlDriver
import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.sync.client.engine.FieldRevisions
import app.moneta.sync.client.engine.Replica
import app.moneta.sync.client.engine.Stamps
import app.moneta.sync.client.store.SyncLocal
import app.moneta.sync.client.store.SyncStore
import app.moneta.sync.protocol.api.PushRequest
import app.moneta.sync.protocol.entity.EntitySchemas
import app.moneta.sync.protocol.entity.validate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val SEED = 11_5
private const val ROUNDS = 40
private val day = LocalDate(2026, 12, 1)

/**
 * Random edits of two devices, the phone in cycles of the version up to 1.3.1 with a clock ahead and answers lost, then its
 * update: every round has to end with one state everywhere, lists that can be read and nothing left waiting.
 */
class RepairModelTest {
    private val family = SkewedFamily()

    @AfterTest
    fun tearDown() = family.close()

    /** A cycle as it was: stamps go as they are, and what was sent is taken for what the server has. */
    private suspend fun SkewedFamily.oldCycle(stamps: Stamps, answered: Boolean) {
        val store = SyncStore(phone.database.syncQueries)
        val local = SyncLocal(phone.database.syncQueries)
        val replica = Replica(phone.database.syncQueries, phone.get<SqlDriver>(), store, stamps, FieldRevisions.CURRENT) { error("No new ids") }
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
        val batch = phone.database.transactionWithResult { replica.pushBatch(null) }
        if (batch.isEmpty()) return
        val rejected = tablet.api.push(server.url, token, PushRequest(batch)).rejected.map { it.type to it.id }.toSet()
        if (!answered) return
        phone.database.transaction { replica.acknowledge(batch, rejected) }
        pull()
    }

    private fun SkewedFamily.randomDetails(r: Random, friend: PayeeId): OperationDetails {
        val amount = r.nextLong(1, 9_000)
        return when (r.nextInt(4)) {
            0 -> OperationDetails.Income(ids.account, amount, null, friend.takeIf { r.nextBoolean() })
            1 -> OperationDetails.Debt(ids.account, amount, DebtDirection.entries.random(r), friend)
            else -> OperationDetails.Expense(ids.account, amount, ids.category.takeIf { r.nextBoolean() }, friend.takeIf { r.nextBoolean() })
        }
    }

    private suspend fun SkewedFamily.randomEdit(device: TestClient, r: Random, friend: PayeeId, rule: RecurringOperationId) {
        val alive = device.details() != null
        when (r.nextInt(9)) {
            0, 1, 2 -> if (alive) randomDetails(r, friend).let { details -> device.edit { it.copy(details = details) } }
            3 -> if (alive) "comment ${r.nextInt(100)}".let { text -> device.edit { it.copy(comment = text) } }
            4 -> if (alive) device.operations.delete(ids.operation) else device.operations.restore(ids.operation)
            5, 6 -> device.accounts.updatePlanning(ids.account, AccountGoal(r.nextLong(1, 9_000), LocalDate(2027, r.nextInt(1, 13), 1).takeIf { r.nextBoolean() }), null)
            7 -> device.allocate(r.nextLong(1, 9_000))
            else -> {
                val weekly = RecurrenceRule(day, null, PeriodUnit.WEEK, 1, setOf(DayOfWeek.entries.random(r)))
                val monthly = RecurrenceRule(day, null, PeriodUnit.MONTH, 1, monthDay = r.nextInt(1, 29))
                device.get<RecurringOperationRepository>().update(rule, RecurringOperationInput(OperationDetails.Expense(ids.account, 100, ids.category, null), null, listOf(weekly, monthly).random(r)))
            }
        }
    }

    private suspend fun TestClient.lists() {
        operations.observeOperations(OperationFilter()).first()
        get<RecurringOperationRepository>().observeRecurringOperations().first()
    }

    @Test
    fun `WHEN the old version left lost answers and refused edits EXPECT one readable state everywhere after the update`() = runBlocking {
        // Prepare
        val r = Random(SEED)
        family.setUp()
        val friend = family.tablet.payees.create("Friend")
        val rule = family.tablet.get<RecurringOperationRepository>().create(
            RecurringOperationInput(OperationDetails.Expense(family.ids.account, 100, family.ids.category, null), null, RecurrenceRule(day, null, PeriodUnit.MONTH, 1, monthDay = 5)),
        )
        family.sync(family.tablet, family.phone)
        val expected = emptyList<String>()

        // Do
        val actual = (1..ROUNDS).mapNotNull { round -> family.round(r, friend, rule)?.let { "seed $SEED, round $round: $it" } }

        // Check
        assertEquals(expected, actual)
    }

    /** `null` — the round ended well. */
    private suspend fun SkewedFamily.round(r: Random, friend: PayeeId, rule: RecurringOperationId): String? {
        phone.skew(listOf(4, 6, 60).random(r))
        val stamps = Stamps(phone.database.transactionWithResult { SyncLocal(phone.database.syncQueries).deviceId }!!) { phone.clock.millis }
        repeat(r.nextInt(4, 12)) {
            when (r.nextInt(6)) {
                0, 1 -> randomEdit(phone, r, friend, rule)
                2 -> {
                    randomEdit(tablet, r, friend, rule)
                    sync(tablet)
                }
                3 -> sync(tablet)
                else -> oldCycle(stamps, answered = r.nextInt(3) > 0)
            }
            pass(r.nextInt(0, 3))
        }
        phone.updateFromOld()
        if (r.nextBoolean()) phone.skew(0)
        when (r.nextInt(3)) {
            0 -> phone.spy.loseAnswer = true
            1 -> phone.spy.loseRequest = true
        }
        sync(phone)
        phone.spy.loseAnswer = false
        phone.spy.loseRequest = false
        if (r.nextBoolean()) randomEdit(tablet, r, friend, rule)
        settle()
        val states = everywhere { syncedState().map { Triple(it.type, it.id, it.fields) } to runCatching { lists() }.isSuccess }
        val invalid = tablet.api.pull(server.url, tablet.tokens.read()!!, 0, 1_000).records.mapNotNull { EntitySchemas.of(it.type).validate(it.id, it.fields) }
        val waiting = listOf(phone, tablet).map { it.engine.changesOnlyHere() }
        return when {
            states.any { (_, readable) -> !readable } -> "a list cannot be read"
            states.toSet().size > 1 -> "states differ: ${states.map { it.first.toSet() }.let { all -> all.flatMap { it - all.reduce { a, b -> a intersect b } } }}"
            invalid.isNotEmpty() -> "invalid on the server: $invalid"
            waiting.any { it > 0 } -> "left waiting: $waiting"
            else -> null
        }
    }
}
