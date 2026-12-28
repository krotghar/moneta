package app.moneta.sync.client

import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.ExternalSource
import app.moneta.sync.client.engine.FieldRevisions
import app.moneta.sync.client.store.SyncLocal
import app.moneta.sync.client.store.SyncStore
import app.moneta.sync.protocol.Hlc
import app.moneta.sync.protocol.api.Role
import app.moneta.sync.protocol.api.SessionResponse
import app.moneta.sync.protocol.merge.EntityType
import app.moneta.sync.protocol.merge.FieldValue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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

    /** Everything waiting on the phone becomes known as sent, with its stamps from the future, and the app is updated. */
    private suspend fun SkewedFamily.refusedThenUpdated() {
        phone.engine.capture()
        phone.database.transaction {
            val store = SyncStore(phone.database.syncQueries)
            for (out in store.pendingOutbox()) {
                store.setShadow(out.type, out.id, store.shadow(out.type, out.id).orEmpty() + out.fields)
                store.setOutbox(out.type, out.id, emptyMap())
            }
        }
        update()
    }

    private fun SkewedFamily.update() {
        phone.database.transaction {
            val local = SyncLocal(phone.database.syncQueries)
            local.pullScope = local.pullScope!!.replace(":s1", "")
            local.set("sync.lostEditsResent", null)
        }
        phone.spy.sent.clear()
        phone.spy.pulledAfter.clear()
    }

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
        val expected = Triple(List(3) { goal }, setOf("goalAmount", "goalDate"), 1)

        // Do
        settle()
        val sent = phone.spy.sent.toList()
        val stamps = sent.single().fields.values.map { it.t }.toSet().size
        val actual = Triple(everywhere { accounts.observeAccount(ids.account).first()?.goal }, sent.single().fields.keys, stamps)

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
        phone.edit { it.copy(comment = "waiting") }
        phone.spy.pageSize = 2
        phone.spy.pagesUntilLoss = 1
        val expected = Triple(List(3) { 5_500L to "waiting" }, 1, 1)

        // Do
        settle()
        val loads = phone.spy.pulledAfter.count { it == 0L }
        val sent = phone.spy.sent.size
        val actual = Triple(everywhere { amount() to operations.observeOperation(ids.operation).first()?.comment }, loads, sent)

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
