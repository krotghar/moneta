package app.moneta.sync.client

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
import app.moneta.sync.client.store.SyncLocal
import app.moneta.sync.client.store.SyncStore
import app.moneta.sync.protocol.entity.EntitySchemas
import app.moneta.sync.protocol.entity.validate
import app.moneta.sync.protocol.merge.EntityType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonElement
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val SEED = 4
private const val ROUNDS = 40
private val day = LocalDate(2026, 12, 1)

/**
 * Random edits of two devices, the phone in cycles of the version up to 1.3.1 with a clock ahead and answers lost, then its
 * update: every round has to end with one state everywhere, lists that can be read, nothing left waiting and no edit of the
 * phone lost that waited or that the server had refused for an earlier edit of the phone itself.
 */
class RepairModelTest {
    private val family = SkewedFamily()

    @AfterTest
    fun tearDown() = family.close()

    private fun SkewedFamily.randomDetails(r: Random, friend: PayeeId): OperationDetails {
        val amount = r.nextLong(1, 9_000)
        return when (r.nextInt(4)) {
            0 -> OperationDetails.Income(ids.account, amount, null, friend.takeIf { r.nextBoolean() })
            1 -> OperationDetails.Debt(ids.account, amount, DebtDirection.entries.random(r), friend)
            else -> OperationDetails.Expense(ids.account, amount, ids.category.takeIf { r.nextBoolean() }, friend.takeIf { r.nextBoolean() })
        }
    }

    /** The whole form or only its payee. */
    private suspend fun SkewedFamily.randomForm(device: TestClient, r: Random, friend: PayeeId) {
        val whole = randomDetails(r, friend)
        val payee = friend.takeIf { r.nextBoolean() }
        val onlyPayee = r.nextBoolean()
        device.edit { input ->
            val spent = input.details as? OperationDetails.Expense
            input.copy(details = if (onlyPayee && spent != null) spent.copy(payeeId = payee) else whole)
        }
    }

    private suspend fun SkewedFamily.randomEdit(device: TestClient, r: Random, friend: PayeeId, rule: RecurringOperationId) {
        val alive = device.details() != null
        when (r.nextInt(9)) {
            0, 1, 2 -> if (alive) randomForm(device, r, friend)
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
        repeat(r.nextInt(4, 12)) {
            when (r.nextInt(6)) {
                0, 1 -> randomEdit(phone, r, friend, rule)
                2 -> {
                    randomEdit(tablet, r, friend, rule)
                    exchange(tablet)
                }
                3 -> exchange(tablet)
                else -> oldCycle(answered = r.nextInt(3) > 0)
            }
            pass(r.nextInt(0, 3))
        }
        // What random steps rarely line up: an edit refused for another one, then maybe an edit that waits.
        val kind = r.nextInt(4)
        if (kind > 0) {
            oldCycle(answered = true)
            exchange(tablet)
            if (phone.details() == null) phone.operations.restore(ids.operation)
            pass(10)
            phone.skew(6)
            randomForm(phone, r, friend)
            if (kind == 1) {
                // For an own one: the server has taken it with a stamp ahead.
                pass(2)
                oldCycle(answered = true)
                randomForm(phone, r, friend)
            } else {
                oldCycle(answered = false)
                pass(1)
                exchange(tablet)
                if (tablet.details() != null) randomForm(tablet, r, friend)
                exchange(tablet)
            }
            pass(if (kind == 3) 0 else 1)
            if (kind < 3) oldCycle(answered = true)
            if (r.nextInt(3) == 0) randomForm(phone, r, friend)
        }
        val kept = editsToKeep()
        phone.updateFromOld()
        if (r.nextBoolean()) phone.skew(0)
        when (r.nextInt(3)) {
            0 -> phone.spy.loseAnswer = true
            1 -> phone.spy.loseRequest = true
        }
        exchange(phone)
        phone.spy.loseAnswer = false
        phone.spy.loseRequest = false
        val undisturbed = r.nextBoolean()
        if (!undisturbed) randomEdit(tablet, r, friend, rule)
        settle()
        val states = everywhere { syncedState().map { Triple(it.type, it.id, it.fields) } to runCatching { lists() }.isSuccess }
        val invalid = tablet.api.pull(server.url, tablet.tokens.read()!!, 0, 1_000).records.mapNotNull { EntitySchemas.of(it.type).validate(it.id, it.fields) }
        val waiting = listOf(phone, tablet).map { it.engine.changesOnlyHere() }
        return when {
            states.any { (_, readable) -> !readable } -> "a list cannot be read"
            states.toSet().size > 1 -> "states differ: ${states.map { it.first.toSet() }.let { all -> all.flatMap { it - all.reduce { a, b -> a intersect b } } }}"
            invalid.isNotEmpty() -> "invalid on the server: $invalid"
            waiting.any { it > 0 } -> "left waiting: $waiting"
            undisturbed && kept.any { (record, fields) -> onServer(record.first, record.second).fields.let { now -> fields.any { (name, value) -> now[name]?.v != value } } } -> "an edit of the phone is lost: $kept"
            else -> null
        }
    }

    /** By record: waiting fields; where nothing waits — refused ones, if each is own here and there and they fit the server. */
    private suspend fun SkewedFamily.editsToKeep(): Map<Pair<EntityType, String>, Map<String, JsonElement>> {
        phone.engine.capture()
        val records = tablet.api.pull(server.url, tablet.tokens.read()!!, 0, 1_000).records
        return phone.database.transactionWithResult {
            val store = SyncStore(phone.database.syncQueries)
            val node = SyncLocal(phone.database.syncQueries).deviceId
            records.associate { record ->
                val waiting = store.outbox(record.type, record.id)?.fields.orEmpty()
                val refused = store.shadow(record.type, record.id).orEmpty().filter { (name, own) -> record.fields[name].let { it != null && it.t < own.t && it.v != own.v } }
                val own = refused.all { (name, field) -> field.t.node == node && record.fields.getValue(name).t.node == node }
                val fits = EntitySchemas.of(record.type).validate(record.id, record.fields + refused) == null
                (record.type to record.id) to (waiting.ifEmpty { refused.takeIf { own && fits }.orEmpty() }).mapValues { it.value.v }
            }.filterValues { it.isNotEmpty() }
        }
    }
}
