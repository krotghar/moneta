package app.moneta.sync.client

import app.cash.sqldelight.db.SqlDriver
import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.sync.client.engine.SyncEngine
import app.moneta.sync.protocol.merge.EntityType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val YEAR = 365 * 24 * 60
private const val MONTH = 31 * 24 * 60

/** A device whose clock is ahead of the server's: the family ends with one value, and it is the last one entered. */
class ClockSkewTest {
    private val family = SkewedFamily()

    @AfterTest
    fun tearDown() = family.close()

    private fun test(block: suspend SkewedFamily.() -> Unit) = runBlocking {
        family.setUp()
        family.block()
    }

    @Test
    fun `WHEN the answer is lost and the amount is changed later elsewhere EXPECT the later amount everywhere`() = test {
        // Prepare
        val expected = List(3) { 4_500L }

        // Do
        phone.skew(6)
        phone.pay(5_000)
        phone.spy.loseAnswer = true
        sync(phone)
        pass(1)
        tablet.pay(4_500)
        settle()
        val actual = everywhere { amount() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the clock is put right before the lost push is repeated EXPECT the later amount everywhere`() = test {
        // Prepare
        val expected = List(3) { 4_500L }

        // Do
        phone.skew(60)
        phone.pay(5_000)
        phone.spy.loseAnswer = true
        sync(phone)
        phone.skew(0)
        pass(1)
        tablet.pay(4_500)
        settle()
        val actual = everywhere { amount() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the lost push is repeated a month later EXPECT the amount changed meanwhile everywhere`() = test {
        // Prepare
        val expected = List(3) { 4_500L }

        // Do
        phone.skew(60)
        phone.pay(5_000)
        phone.spy.loseAnswer = true
        sync(phone)
        pass(1)
        tablet.pay(4_500)
        sync(tablet)
        pass(MONTH)
        settle()
        val actual = everywhere { amount() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an amount sent late is corrected at once EXPECT the correction everywhere`() = test {
        // Prepare
        val expected = List(3) { 5_500L }

        // Do
        phone.skew(6)
        phone.pay(5_000)
        pass(2)
        sync(phone)
        phone.pay(5_500)
        sync(phone)
        settle()
        val actual = everywhere { amount() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an amount just received from a clock slightly ahead is corrected EXPECT the correction everywhere`() = test {
        // Prepare
        val expected = List(3) { 5_000L }

        // Do
        phone.skew(6)
        tablet.skew(1)
        tablet.pay(4_500)
        sync(tablet, phone)
        phone.pay(5_000)
        sync(phone)
        settle()
        val actual = everywhere { amount() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one field of a group is changed right after another EXPECT both changes everywhere`() = test {
        // Prepare
        val date = LocalDate(2027, 6, 1)
        val expected = List(3) { AccountGoal(5_000, date) }

        // Do
        phone.skew(6)
        phone.accounts.updatePlanning(ids.account, AccountGoal(5_000, null), null)
        pass(2)
        sync(phone)
        phone.accounts.updatePlanning(ids.account, AccountGoal(5_000, date), null)
        sync(phone)
        settle()
        val actual = everywhere { accounts.observeAccount(ids.account).first()?.goal }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two devices ahead change different fields of a group EXPECT the group of the later one everywhere`() = test {
        // Prepare
        val date = LocalDate(2027, 1, 1)
        phone.accounts.updatePlanning(ids.account, AccountGoal(100, date), null)
        sync(phone, tablet)
        pass(1)
        val expected = List(3) { AccountGoal(999, date) }

        // Do
        tablet.skew(4)
        tablet.accounts.updatePlanning(ids.account, AccountGoal(100, LocalDate(2027, 5, 1)), null)
        sync(tablet)
        phone.skew(6)
        phone.accounts.updatePlanning(ids.account, AccountGoal(999, date), null)
        sync(phone)
        settle()
        val actual = everywhere { accounts.observeAccount(ids.account).first()?.goal }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a device ahead gives a category to an expense that became a debt elsewhere EXPECT one operation everywhere`() = test {
        // Prepare
        val friend = tablet.payees.create("Friend")
        phone.edit { it.copy(details = OperationDetails.Expense(ids.account, 1_000, null, null)) }
        sync(phone, tablet, phone)
        pass(1)
        val spent = OperationDetails.Expense(ids.account, 1_000, ids.category, null)
        val expected = List(3) { spent }

        // Do
        tablet.skew(4)
        tablet.edit { it.copy(details = OperationDetails.Debt(ids.account, 1_000, DebtDirection.RECEIVED, friend)) }
        sync(tablet)
        phone.skew(6)
        phone.edit { it.copy(details = spent) }
        sync(phone)
        settle()
        val actual = everywhere { details() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the answer is lost and the expense becomes an income elsewhere EXPECT the income everywhere`() = test {
        // Prepare
        val income = OperationDetails.Income(ids.account, 700, null, null)
        val expected = List(3) { income }

        // Do
        phone.skew(60)
        phone.pay(5_000)
        phone.spy.loseAnswer = true
        sync(phone)
        pass(1)
        tablet.edit { it.copy(details = income) }
        settle()
        val actual = everywhere { details() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the answer to a deletion is lost and the operation is restored elsewhere EXPECT it alive everywhere`() = test {
        // Prepare
        val expected = List(3) { 1_000L }

        // Do
        phone.skew(60)
        phone.operations.delete(ids.operation)
        phone.spy.loseAnswer = true
        sync(phone)
        pass(1)
        sync(tablet)
        tablet.operations.restore(ids.operation)
        settle()
        val actual = everywhere { amount() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the answer to a return is lost and the operation is deleted elsewhere EXPECT it deleted everywhere`() = test {
        // Prepare
        phone.operations.delete(ids.operation)
        sync(phone, tablet)
        pass(1)
        val expected = List(3) { null }

        // Do
        phone.skew(60)
        phone.operations.restore(ids.operation)
        phone.spy.loseAnswer = true
        sync(phone)
        pass(1)
        sync(tablet)
        tablet.operations.delete(ids.operation)
        settle()
        val actual = everywhere { amount() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the answer to an envelope change is lost and it is changed later elsewhere EXPECT the later amount everywhere`() = test {
        // Prepare
        val expected = List(3) { 4_500L }

        // Do
        phone.skew(60)
        phone.allocate(5_000)
        phone.spy.loseAnswer = true
        sync(phone)
        pass(1)
        tablet.allocate(4_500)
        settle()
        val actual = everywhere { allocated() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the clock was a year ahead once EXPECT an edit made offline later loses to a newer one`() = test {
        // Prepare
        phone.skew(YEAR)
        phone.edit { it.copy(comment = "year ahead") }
        sync(phone)
        phone.skew(0)
        val expected = List(3) { 4_500L }

        // Do
        pass(60)
        phone.pay(5_000)
        pass(30)
        tablet.pay(4_500)
        settle()
        val actual = everywhere { amount() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the clock was a year ahead once EXPECT own edits kept in order and sent with their time`() = test {
        // Prepare
        phone.skew(YEAR)
        phone.pay(2_000)
        sync(phone)
        phone.skew(0)
        phone.spy.sent.clear()
        val times = mutableListOf<Long>()

        // Do
        for (amount in listOf(5_000L, 5_500L)) {
            pass(1)
            times += phone.clock.millis
            phone.pay(amount)
            sync(phone)
        }
        settle()
        val sentAt = phone.spy.sent.map { it.fields.getValue("outcomeAmount").t.wallMillis }
        val actual = sentAt to everywhere { amount() }

        // Check
        val expected = times to List(3) { 5_500L }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the clock is put right EXPECT a correction of an amount from a clock slightly ahead kept everywhere`() = test {
        // Prepare
        tablet.skew(4)
        tablet.pay(4_500)
        sync(tablet, phone)
        phone.skew(YEAR)
        phone.edit { it.copy(comment = "year ahead") }
        sync(phone)
        phone.skew(0)
        val expected = List(3) { 5_000L }

        // Do
        pass(1)
        phone.pay(5_000)
        sync(phone)
        settle()
        val actual = everywhere { amount() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the clocks are right EXPECT every edit sent once with the time it was made`() = test {
        // Prepare
        phone.spy.sent.clear()
        val first = phone.clock.millis
        val second = first + 10 * 60_000
        val expected = listOf(mapOf("outcomeAmount" to first), mapOf("outcomeAmount" to second, "comment" to second))

        // Do
        phone.pay(5_000)
        pass(3)
        sync(phone)
        pass(7)
        phone.edit { it.copy(comment = "dinner", details = OperationDetails.Expense(ids.account, 5_500, ids.category, null)) }
        settle()
        val actual = phone.spy.sent.map { record -> record.fields.mapValues { it.value.t.wallMillis }.filterValues { it >= first } }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the clock is four minutes ahead EXPECT the stamp sent as it is`() = test {
        // Prepare
        phone.skew(4)
        phone.spy.sent.clear()
        val expected = listOf(phone.clock.millis)

        // Do
        phone.pay(5_000)
        sync(phone)
        val actual = phone.spy.sent.filter { it.type == EntityType.OPERATION }.map { it.fields.getValue("outcomeAmount").t.wallMillis }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the clock stays ahead through restarts and lost answers EXPECT the last amount everywhere each time`() = test {
        // Prepare
        phone.skew(60)
        val amounts = List(6) { 5_000L + it }
        val expected = amounts.map { listOf(it, it) }

        // Do
        val actual = amounts.mapIndexed { i, amount ->
            val engine = SyncEngine(phone.database, phone.get<SqlDriver>(), phone.api, phone.tokens, phone.clock, Dispatchers.IO)
            phone.pay(amount - 100)
            phone.spy.loseAnswer = i % 2 == 0
            engine.sync()
            phone.pay(amount)
            repeat(2) { engine.sync() }
            sync(tablet)
            listOf(phone.amount(), tablet.amount())
        }

        // Check
        assertEquals(expected, actual)
    }
}
