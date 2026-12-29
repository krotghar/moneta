package app.moneta.sync.client

import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.ExternalSource
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.sync.client.engine.FieldRevisions
import app.moneta.sync.client.store.SyncLocal
import app.moneta.sync.client.store.SyncStore
import app.moneta.sync.protocol.Hlc
import app.moneta.sync.protocol.api.PushRequest
import app.moneta.sync.protocol.api.Role
import app.moneta.sync.protocol.api.SessionResponse
import app.moneta.sync.protocol.merge.EntityType
import app.moneta.sync.protocol.merge.FieldValue
import app.moneta.sync.protocol.merge.SyncRecord
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The first sync after an update from a version that took the server to have what it had refused. */
class LostEditsTest {
    private val family = SkewedFamily()

    @AfterTest
    fun tearDown() = family.close()

    private fun test(block: suspend SkewedFamily.() -> Unit) = runBlocking {
        family.setUp()
        family.block()
    }

    /** The server refuses what waits on the phone and does not say so; then the app is updated. */
    private suspend fun SkewedFamily.refusedThenUpdated() {
        oldCycle(answered = true)
        update()
    }

    private fun SkewedFamily.update() = phone.updateFromOld()

    /** An amount of the phone the server took with a stamp ahead, so that the next one was refused. */
    private suspend fun SkewedFamily.ownCorrectionRefused() {
        phone.skew(6)
        phone.pay(5_000)
        pass(2)
        sync(phone)
        phone.pay(5_500)
        refusedThenUpdated()
        phone.skew(0)
        pass(10)
    }

    private suspend fun SkewedFamily.correctionOfAnothersEditRefused() {
        tablet.skew(4)
        tablet.pay(4_500)
        sync(tablet, phone)
        phone.skew(60)
        phone.pay(5_000)
        refusedThenUpdated()
        phone.skew(0)
        pass(10)
    }

    @Test
    fun `WHEN own correction was refused EXPECT it everywhere after the update`() = test {
        // Prepare
        ownCorrectionRefused()
        val expected = List(3) { 5_500L }

        // Do
        settle()
        val actual = everywhere { amount() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the server has an edit of another device EXPECT it everywhere and nothing sent`() = test {
        // Prepare
        correctionOfAnothersEditRefused()
        val expected = List(3) { 4_500L } to 0

        // Do
        settle()
        val sent = phone.spy.sent.size
        val actual = everywhere { amount() } to sent

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another device changed the comment meanwhile EXPECT own amount and that comment everywhere`() = test {
        // Prepare
        ownCorrectionRefused()
        tablet.edit { it.copy(comment = "dinner") }
        sync(tablet)
        val expected = List(3) { 5_500L to "dinner" }

        // Do
        settle()
        val actual = everywhere { amount() to operations.observeOperation(ids.operation).first()?.comment }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the device joined the family again EXPECT the amount of the family and nothing sent`() = test {
        // Prepare
        ownCorrectionRefused()
        phone.engine.leave()
        phone.engine.join(server.url, tablet.engine.createInvite().code, "Member", "Phone")
        val expected = List(3) { 5_000L } to 0

        // Do
        settle()
        val sent = phone.spy.sent.size
        val actual = everywhere { amount() } to sent

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the edit on the server is of a former id of the device EXPECT the amount of the server and nothing sent`() = test {
        // Prepare
        ownCorrectionRefused()
        phone.database.transaction { SyncLocal(phone.database.syncQueries).deviceId = "00000000-0000-0000-0000-0000000000d2" }
        val expected = 5_000L to 0

        // Do
        sync(phone)
        val actual = phone.amount() to phone.spy.sent.size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a refused group was partly changed before EXPECT the whole group of this device everywhere`() = test {
        // Prepare
        val goal = AccountGoal(5_500, LocalDate(2027, 6, 1))
        phone.skew(6)
        phone.accounts.updatePlanning(ids.account, AccountGoal(5_000, goal.date), null)
        pass(2)
        sync(phone)
        phone.accounts.updatePlanning(ids.account, goal, null)
        refusedThenUpdated()
        phone.skew(0)
        pass(10)
        val expected = List(3) { goal } to listOf(setOf("goalAmount", "goalDate"))

        // Do
        settle()
        val sent = phone.spy.sent.map { it.fields.keys }
        val actual = everywhere { accounts.observeAccount(ids.account).first()?.goal } to sent

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a group was changed later by another device EXPECT its whole group everywhere and nothing sent`() = test {
        // Prepare
        val goal = AccountGoal(4_500, LocalDate(2028, 1, 1))
        phone.accounts.updatePlanning(ids.account, AccountGoal(5_000, null), null)
        sync(phone, tablet)
        pass(1)
        tablet.skew(4)
        tablet.accounts.updatePlanning(ids.account, goal, null)
        sync(tablet, phone)
        phone.skew(60)
        phone.accounts.updatePlanning(ids.account, AccountGoal(5_000, goal.date), null)
        refusedThenUpdated()
        phone.skew(0)
        pass(10)
        val expected = List(3) { goal } to 0

        // Do
        settle()
        val sent = phone.spy.sent.size
        val actual = everywhere { accounts.observeAccount(ids.account).first()?.goal } to sent

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN own deletion was refused EXPECT the operation deleted everywhere`() = test {
        // Prepare
        phone.operations.delete(ids.operation)
        sync(phone)
        pass(1)
        phone.skew(6)
        phone.operations.restore(ids.operation)
        pass(2)
        sync(phone)
        phone.operations.delete(ids.operation)
        refusedThenUpdated()
        phone.skew(0)
        pass(10)
        val expected = List(3) { null }

        // Do
        settle()
        val actual = everywhere { amount() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN own return was refused EXPECT the operation alive everywhere`() = test {
        // Prepare
        phone.skew(6)
        phone.operations.delete(ids.operation)
        pass(2)
        sync(phone)
        phone.operations.restore(ids.operation)
        refusedThenUpdated()
        phone.skew(0)
        pass(10)
        val expected = List(3) { 1_000L }

        // Do
        settle()
        val actual = everywhere { amount() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another device changes the amount between the load and the push EXPECT that amount everywhere`() = test {
        // Prepare
        ownCorrectionRefused()
        phone.spy.beforePush = {
            pass(1)
            tablet.pay(4_500)
            sync(tablet)
        }
        val expected = List(3) { 4_500L }

        // Do
        settle()
        val actual = everywhere { amount() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the load breaks in the middle EXPECT it continued, own correction and waiting edit sent once`() = test {
        // Prepare
        ownCorrectionRefused()
        phone.allocate(7_000)
        phone.spy.pageSize = 2
        phone.spy.pagesUntilLoss = 1
        val expected = Triple(List(3) { 5_500L to 7_000L }, 1, 2)

        // Do
        settle()
        val loads = phone.spy.pulledAfter.count { it == 0L }
        val sent = phone.spy.sent.size
        val actual = Triple(everywhere { amount() to allocated() }, loads, sent)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the update also brings new fields EXPECT everything loaded once`() = test {
        // Prepare
        ownCorrectionRefused()
        phone.database.transaction {
            val local = SyncLocal(phone.database.syncQueries)
            local.pullScope = local.pullScope!!.removeSuffix(":f${FieldRevisions.CURRENT}")
            local.set(SyncLocal.FIELDS_REVISION, null)
        }
        val expected = List(3) { 5_500L } to 1

        // Do
        settle()
        val loads = phone.spy.pulledAfter.count { it == 0L }
        val actual = everywhere { amount() } to loads

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing was refused EXPECT one load that changes no row, no known stamp and sends nothing`() = test {
        // Prepare
        phone.pay(5_000)
        sync(phone, tablet)
        pass(1)
        tablet.edit { it.copy(comment = "dinner") }
        sync(tablet, phone)
        fun state() = phone.syncedState() to
            phone.database.transactionWithResult { EntityType.entries.map { SyncStore(phone.database.syncQueries).shadows(it) } }
        val expected = listOf(state(), 0, 0, 1)
        update()

        // Do
        val received = phone.engine.syncOnce().received
        val actual = listOf(state(), received, phone.spy.sent.size, phone.spy.pulledAfter.count { it == 0L })

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another device changed the amount before the load but sends it after EXPECT that amount everywhere`() = test {
        // Prepare
        ownCorrectionRefused()
        tablet.pay(4_500)
        pass(1)
        val expected = List(3) { 4_500L }

        // Do
        sync(phone)
        settle()
        val actual = everywhere { amount() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another device changed only the category before the load but sends it after EXPECT own amount and that category everywhere`() = test {
        // Prepare
        ownCorrectionRefused()
        val drinks = tablet.categories.create(CategoryInput(null, "Drinks", CategoryKind.EXPENSE, false, null, null))
        val changed = OperationDetails.Expense(ids.account, 5_500, drinks, null)
        val unchanged = tablet.amount()!!
        tablet.edit { it.copy(details = OperationDetails.Expense(ids.account, unchanged, drinks, null)) }
        pass(1)
        val expected = List(3) { changed }

        // Do
        sync(phone)
        settle()
        val actual = everywhere { details() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another device changed the category before the update EXPECT own amount and that category everywhere`() = test {
        // Prepare
        ownCorrectionRefused()
        sync(tablet)
        val drinks = tablet.categories.create(CategoryInput(null, "Drinks", CategoryKind.EXPENSE, false, null, null))
        tablet.edit { it.copy(details = OperationDetails.Expense(ids.account, 5_000, drinks, null)) }
        sync(tablet)
        val expected = List(3) { OperationDetails.Expense(ids.account, 5_500, drinks, null) }

        // Do
        settle()
        val actual = everywhere { details() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN own fields do not fit the operation of the server EXPECT its operation everywhere and nothing sent`() = test {
        // Prepare
        phone.skew(6)
        phone.pay(5_000)
        pass(2)
        sync(phone)
        // Only the amount was taken from this device before: the other fields of the form are not its own on the server.
        phone.edit { it.copy(details = OperationDetails.Income(ids.account, 700, null, null)) }
        refusedThenUpdated()
        phone.skew(0)
        pass(10)
        val expected = List(3) { OperationDetails.Expense(ids.account, 5_000, ids.category, null) } to 0

        // Do
        settle()
        val sent = phone.spy.sent.size
        val actual = everywhere { details() } to sent

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an edit of the refused goal waits EXPECT the whole goal of this device everywhere`() = test {
        // Prepare
        val others = AccountGoal(4_500, LocalDate(2028, 1, 1))
        val refused = AccountGoal(5_500, LocalDate(2027, 6, 1))
        val waiting = refused.copy(date = LocalDate(2027, 9, 1))
        tablet.skew(4)
        tablet.accounts.updatePlanning(ids.account, others, null)
        sync(tablet, phone)
        phone.skew(6)
        phone.accounts.updatePlanning(ids.account, refused, null)
        refusedThenUpdated()
        pass(1)
        phone.accounts.updatePlanning(ids.account, waiting, null)
        val expected = List(3) { waiting }

        // Do
        settle()
        val actual = everywhere { accounts.observeAccount(ids.account).first()?.goal }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an edit of the refused schedule waits EXPECT the whole schedule of this device everywhere`() = test {
        // Prepare
        val start = LocalDate(2026, 12, 1)
        val details = OperationDetails.Expense(ids.account, 2_000, ids.category, null)
        fun weekly(day: DayOfWeek) = RecurrenceRule(start, null, PeriodUnit.WEEK, 1, setOf(day))
        val monthly = RecurrenceRule(start, null, PeriodUnit.MONTH, 1, emptySet())
        tablet.skew(4)
        val id = tablet.get<RecurringOperationRepository>().create(RecurringOperationInput(details, null, monthly))
        sync(tablet, phone)
        val recurring = phone.get<RecurringOperationRepository>()
        phone.skew(6)
        recurring.update(id, RecurringOperationInput(details, null, weekly(DayOfWeek.MONDAY)))
        refusedThenUpdated()
        pass(1)
        recurring.update(id, RecurringOperationInput(details, null, weekly(DayOfWeek.TUESDAY)))
        val expected = List(3) { weekly(DayOfWeek.TUESDAY) }

        // Do
        settle()
        val actual = everywhere { get<RecurringOperationRepository>().observeRecurringOperations().first().single().rule }

        // Check
        assertEquals(expected, actual)
    }

    /** What waits on the phone reaches the server with its stamps as they are; the phone does not learn it. */
    private suspend fun SkewedFamily.sendWithoutAnswer() {
        phone.engine.capture()
        phone.database.transactionWithResult { SyncStore(phone.database.syncQueries).pendingOutbox() }.forEach { out ->
            val whole = phone.database.transactionWithResult { SyncStore(phone.database.syncQueries).shadow(out.type, out.id) }!! + out.fields
            tablet.api.push(server.url, phone.tokens.read()!!, PushRequest(listOf(SyncRecord(out.type, out.id, whole))))
        }
    }

    private suspend fun SkewedFamily.sentWithoutAnswerThenUpdated() {
        phone.skew(6)
        phone.pay(5_000)
        sendWithoutAnswer()
        pass(1)
        tablet.pay(4_500)
        sync(tablet)
        update()
    }

    @Test
    fun `WHEN the old version lost an answer and the stamp is no longer far ahead EXPECT one amount everywhere`() = test {
        // Prepare
        sentWithoutAnswerThenUpdated()
        pass(1)
        val expected = List(3) { 5_000L }

        // Do
        sync(phone)
        settle()
        val actual = everywhere { amount() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the old version lost an answer and the stamp is past EXPECT one amount everywhere`() = test {
        // Prepare
        sentWithoutAnswerThenUpdated()
        pass(30)
        val expected = List(3) { 5_000L }

        // Do
        settle()
        val actual = everywhere { amount() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the old version lost the answer to a new operation EXPECT one amount everywhere`() = test {
        // Prepare
        phone.skew(6)
        val created = phone.operations.create(OperationInput(LocalDate(2026, 12, 1), OperationDetails.Expense(ids.account, 5_000, ids.category, null), null, emptySet()))
        phone.engine.capture()
        val out = phone.database.transactionWithResult { SyncStore(phone.database.syncQueries).pendingOutbox() }.single()
        val sample = onServer(EntityType.OPERATION, ids.operation.value.toString())
        tablet.api.push(server.url, phone.tokens.read()!!, PushRequest(listOf(sample.copy(id = out.id, fields = out.fields, revision = null))))
        sync(tablet)
        pass(1)
        tablet.operations.update(created, OperationInput(LocalDate(2026, 12, 1), OperationDetails.Expense(ids.account, 4_500, ids.category, null), null, emptySet()))
        sync(tablet)
        update()
        pass(1)
        val expected = List(3) { 5_000L }

        // Do
        sync(phone)
        settle()
        val actual = everywhere { (operations.observeOperation(created).first()?.details as? OperationDetails.Expense)?.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a given up import key waits EXPECT its stamp not moved by the load`() = test {
        // Prepare
        val key = ExternalRef(ExternalSource.ZENMONEY, "m-1")
        val payees = listOf(phone.payees.create("A", key), phone.payees.create("B"), phone.payees.create("C"))
        sync(phone, tablet)
        pass(1)
        tablet.payees.merge(payees[0], payees[1])
        sync(tablet)
        pass(1)
        phone.payees.merge(payees[0], payees[2])
        update()
        suspend fun stamp() = onServer(EntityType.PAYEE, payees[1].value.toString()).fields.getValue("externalId").t
        val expected = List(3) { payees[2] } to stamp().let { it.copy(node = "${it.node}-0") }

        // Do
        settle()
        val actual = everywhere { this.payees.findByExternalRef(key)?.id } to stamp()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another edit of the same operation waits EXPECT it everywhere with the amount of the server`() = test {
        // Prepare
        ownCorrectionRefused()
        phone.edit { it.copy(comment = "waiting") }
        val expected = List(3) { 5_000L to "waiting" }

        // Do
        settle()
        val actual = everywhere { amount() to operations.observeOperation(ids.operation).first()?.comment }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an operation turned into a debt waits and its payee was refused EXPECT the whole debt everywhere`() = test {
        // Prepare
        tablet.skew(4)
        val payee = tablet.payees.create("Friend")
        sync(tablet, phone)
        pass(1)
        val spent = OperationDetails.Expense(ids.account, 1_000, ids.category, null)
        // The tablet has the last word on the payee before the phone gives it one and is refused.
        tablet.edit { it.copy(details = spent.copy(payeeId = payee)) }
        sync(tablet)
        tablet.edit { it.copy(details = spent) }
        sync(tablet, phone)
        phone.skew(6)
        phone.edit { it.copy(details = spent.copy(payeeId = payee)) }
        refusedThenUpdated()
        pass(1)
        val debt = OperationDetails.Debt(ids.account, 1_000, DebtDirection.GIVEN, payee, ids.category)
        phone.edit { it.copy(details = debt) }
        val expected = List(3) { listOf(debt) }

        // Do
        settle()
        val actual = everywhere { operations.observeOperations(OperationFilter()).first().map { it.details } }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the repeat of an answered edit fails after the load and the amount changes elsewhere EXPECT one amount everywhere`() = test {
        // Prepare
        val expected = List(2) { true }

        // Do
        val actual = listOf<(SpyApi) -> Unit>({ it.loseRequest = true }, { it.loseAnswer = true }).map { lose ->
            phone.skew(6)
            phone.pay(5_000)
            sendWithoutAnswer()
            pass(2)
            update()
            lose(phone.spy)
            sync(phone, tablet)
            pass(1)
            tablet.pay(4_500)
            sync(tablet, phone)
            settle()
            everywhere { amount() }.toSet().size == 1
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new edit waits during the load EXPECT it kept over an earlier amount and lost to a later one`() = test {
        // Prepare
        tablet.pay(4_000)
        pass(1)
        phone.pay(5_000)
        update()
        sync(tablet, phone, tablet)
        val overEarlier = everywhere { amount() }
        pass(1)
        phone.pay(6_000)
        update()
        pass(1)
        tablet.pay(4_500)
        val expected = List(3) { 5_000L } to List(3) { 4_500L }

        // Do
        settle()
        val actual = overEarlier to everywhere { amount() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the push after the load does not arrive EXPECT the same stamp sent again`() = test {
        // Prepare
        sentWithoutAnswerThenUpdated()
        pass(1)
        phone.spy.loseRequest = true

        // Do
        sync(phone)
        pass(1)
        sync(phone)
        val stamps = phone.spy.sent.map { it.fields.getValue("outcomeAmount").t }
        val actual = stamps.size to stamps.toSet().size

        // Check
        val expected = 2 to 1
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a record cannot be written for long EXPECT one load, and own amount sent once it can be written`() = test {
        // Prepare
        ownCorrectionRefused()
        val token = tablet.tokens.read()!!
        val ghost = "00000000-0000-0000-0000-0000000000e1"
        val operation = onServer(EntityType.OPERATION, ids.operation.value.toString())
        val account = onServer(EntityType.ACCOUNT, ids.account.value.toString())
        val moved = Hlc(now, 0, "another")
        tablet.api.push(server.url, token, PushRequest(listOf(
            operation.copy(revision = null, fields = operation.fields + ("outcomeAccountId" to FieldValue(JsonPrimitive(ghost), moved))),
        )))
        repeat(3) { sync(phone) }
        val loads = phone.spy.pulledAfter.count { it == 0L }
        val sentWhileStuck = phone.spy.sent.size
        tablet.api.push(server.url, token, PushRequest(listOf(account.copy(id = ghost, revision = null))))
        val expected = Triple(1, 0, List(3) { 5_500L })

        // Do
        settle()
        val actual = Triple(loads, sentWhileStuck, everywhere { amount() })

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another device that saw the own edit changed it EXPECT its category kept and the waiting amount sent`() = test {
        // Prepare
        val (drinks, travel) = listOf("Drinks", "Travel").map { tablet.categories.create(CategoryInput(null, it, CategoryKind.EXPENSE, false, null, null)) }
        sync(tablet, phone)
        phone.skew(4)
        phone.edit { it.copy(details = OperationDetails.Expense(ids.account, 1_000, drinks, null)) }
        oldCycle(answered = true)
        pass(1)
        sync(tablet)
        tablet.edit { it.copy(details = OperationDetails.Expense(ids.account, 1_000, travel, null)) }
        sync(tablet)
        phone.edit { it.copy(details = OperationDetails.Expense(ids.account, 5_000, drinks, null)) }
        update()
        val expected = List(3) { OperationDetails.Expense(ids.account, 5_000, travel, null) }

        // Do
        settle()
        val actual = everywhere { details() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another device that saw the unanswered amount changed it EXPECT the later amount everywhere`() = test {
        // Prepare
        phone.skew(4)
        phone.pay(5_000)
        oldCycle(answered = false)
        pass(1)
        sync(tablet)
        tablet.pay(4_500)
        sync(tablet)
        update()
        val expected = List(3) { 4_500L }

        // Do
        settle()
        val actual = everywhere { amount() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another device that saw the amount of the server changed it offline EXPECT that amount and not the refused one`() = test {
        // Prepare
        phone.skew(6)
        phone.pay(5_000)
        pass(2)
        oldCycle(answered = true)
        phone.pay(5_500)
        refusedThenUpdated()
        sync(tablet)
        tablet.pay(4_500)
        val expected = List(3) { 4_500L }

        // Do
        sync(phone)
        settle()
        val actual = everywhere { amount() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the comment was refused with a form that does not fit EXPECT the own comment and the operation of the server`() = test {
        // Prepare
        phone.skew(6)
        phone.edit { it.copy(comment = "first", details = OperationDetails.Expense(ids.account, 5_000, ids.category, null)) }
        pass(2)
        oldCycle(answered = true)
        phone.edit { it.copy(comment = "second", details = OperationDetails.Income(ids.account, 700, null, null)) }
        refusedThenUpdated()
        phone.skew(0)
        pass(10)
        val expected = List(3) { "second" to OperationDetails.Expense(ids.account, 5_000, ids.category, null) }

        // Do
        settle()
        val actual = everywhere { operations.observeOperation(ids.operation).first()!!.let { it.comment to it.details } }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a version without key stamps lost the answer to a merge EXPECT one holder of the key everywhere`() = test {
        // Prepare
        val key = ExternalRef(ExternalSource.ZENMONEY, "m-1")
        val (a, b, c) = listOf(phone.payees.create("A", key), phone.payees.create("B"), phone.payees.create("C"))
        sync(phone, tablet)
        pass(1)
        phone.skew(6)
        phone.payees.merge(a, b)
        oldCycle(answered = false)
        pass(1)
        sync(tablet)
        tablet.payees.merge(b, c)
        sync(tablet)
        pass(1)
        update()

        // Do
        settle()
        val actual = everywhere { payees.findByExternalRef(key)?.id }.toSet().let { it.size to (null in it) }

        // Check
        val expected = 1 to false
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another device that saw the goal of the server changed its date offline EXPECT the whole goal of that device`() = test {
        // Prepare
        val date = LocalDate(2027, 6, 1)
        val others = AccountGoal(5_000, LocalDate(2028, 1, 1))
        phone.skew(6)
        phone.accounts.updatePlanning(ids.account, AccountGoal(5_000, date), null)
        pass(2)
        oldCycle(answered = true)
        // The date is refused too and then returned: it is the same here and on the server, but known here as a later one.
        phone.accounts.updatePlanning(ids.account, AccountGoal(5_500, LocalDate(2027, 9, 1)), null)
        oldCycle(answered = true)
        phone.accounts.updatePlanning(ids.account, AccountGoal(5_500, date), null)
        refusedThenUpdated()
        sync(tablet)
        tablet.accounts.updatePlanning(ids.account, others, null)
        val expected = List(3) { others }

        // Do
        sync(phone)
        settle()
        val actual = everywhere { accounts.observeAccount(ids.account).first()?.goal }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the known edit is of another device and the one on the server is own EXPECT the amount of the server and nothing sent`() = test {
        // Prepare
        phone.pay(5_000)
        sync(phone)
        val id = ids.operation.value.toString()
        // The server went back to a copy made before the edit of the tablet.
        phone.database.transaction {
            val store = SyncStore(phone.database.syncQueries)
            val known = store.shadow(EntityType.OPERATION, id)!!
            store.setShadow(EntityType.OPERATION, id, known + ("outcomeAmount" to FieldValue(JsonPrimitive(7_000), Hlc(now + 1_000, 0, "tablet"))))
        }
        update()
        val expected = 5_000L to 0

        // Do
        sync(phone)
        val actual = phone.amount() to phone.spy.sent.size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only a record that cannot be written is left to repair EXPECT an edit of another one sent with its time`() = test {
        // Prepare
        val operation = onServer(EntityType.OPERATION, ids.operation.value.toString())
        val ghost = "outcomeAccountId" to FieldValue(JsonPrimitive("00000000-0000-0000-0000-0000000000e1"), Hlc(now, 0, "another"))
        tablet.api.push(server.url, tablet.tokens.read()!!, PushRequest(listOf(operation.copy(revision = null, fields = operation.fields + ghost))))
        update()
        sync(phone)
        tablet.allocate(6_000)
        sync(tablet)
        pass(1)
        phone.allocate(7_000)
        val expected = listOf(phone.clock.millis)

        // Do
        sync(phone)
        val actual = phone.spy.sent.filter { it.type == EntityType.BUDGET_ALLOCATION }.map { it.fields.getValue("amount").t.wallMillis }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a rejected record is loaded EXPECT it still rejected and not sent`() = test {
        // Prepare
        phone.pay(5_000)
        phone.engine.capture()
        val id = ids.operation.value.toString()
        phone.database.transaction {
            val store = SyncStore(phone.database.syncQueries)
            store.setOutbox(EntityType.OPERATION, id, store.outbox(EntityType.OPERATION, id)!!.fields, rejected = true)
        }
        update()
        val expected = true to 0

        // Do
        sync(phone)
        val actual = phone.database.transactionWithResult { SyncStore(phone.database.syncQueries).outbox(EntityType.OPERATION, id)?.rejected } to phone.spy.sent.size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a web tab signs in EXPECT the family loaded once`() = test {
        // Prepare
        val session = phone.database.transactionWithResult {
            val local = SyncLocal(phone.database.syncQueries)
            SessionResponse(local.familyId!!, local.memberId!!, local.deviceId!!, Role.MEMBER, "", now)
        }.copy(token = phone.tokens.read()!!)
        phone.spy.pulledAfter.clear()
        val expected = 1

        // Do
        phone.engine.signIn(server.url, session)
        settle()
        val actual = phone.spy.pulledAfter.count { it == 0L }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an import key was refused EXPECT the key of the server and nothing sent`() = test {
        // Prepare
        val payee = phone.payees.create("Shop", ExternalRef(ExternalSource.ZENMONEY, "m-1"))
        sync(phone)
        phone.database.transaction {
            val store = SyncStore(phone.database.syncQueries)
            val id = payee.value.toString()
            val known = store.shadow(EntityType.PAYEE, id)!!
            val later = known.getValue("externalId").t.let { Hlc(it.wallMillis + 1, it.counter, it.node) }
            phone.database.syncQueries.setPayeeKey("ZENMONEY", "m-2", id)
            store.setShadow(EntityType.PAYEE, id, known + ("externalId" to FieldValue(JsonPrimitive("m-2"), later)))
        }
        update()
        val expected = payee to 0

        // Do
        sync(phone)
        val actual = phone.payees.findByExternalRef(ExternalRef(ExternalSource.ZENMONEY, "m-1"))?.id to phone.spy.sent.size

        // Check
        assertEquals(expected, actual)
    }
}
