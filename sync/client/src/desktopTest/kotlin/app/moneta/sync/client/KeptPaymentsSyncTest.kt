package app.moneta.sync.client

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.RecurringPlan
import app.moneta.core.model.recurring.ScheduleChange
import app.moneta.core.model.recurring.toInput
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** A change of the schedule on one phone next to another one, which may still be 1.3.2 and know nothing of kept payments. */
class KeptPaymentsSyncTest {
    private val server = TestServer()
    // Close to the server clock: the engine takes the server time into its HLC, edits are minutes ahead of it.
    private val start = System.currentTimeMillis()
    private val owner = TestClient("owner", start)
    private val member = TestClient("member", start)

    @AfterTest
    fun tearDown() {
        owner.close()
        member.close()
        server.close()
    }

    private val today = LocalDate(2026, 11, 30)
    private val due = LocalDate(2026, 11, 28)
    private val monthly = RecurrenceRule(due, null, PeriodUnit.MONTH, 1)

    private val TestClient.rules: RecurringOperationRepository get() = get()

    /** The rule both phones know, with the payment of 28 November waiting. */
    private suspend fun rent(): RecurringOperationId {
        val account = owner.accounts.create(AccountInput("Card", AccountType.CARD, CurrencyCode("AMD"), true, false, 0, due, null))
        val id = owner.rules.create(RecurringOperationInput(details(account), null, monthly))
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")
        member.engine.join(server.url, owner.engine.createInvite().code, "Member", "Tablet")
        return id
    }

    private fun details(account: AccountId) = OperationDetails.Expense(account, 1_200_000, null, null)

    private suspend fun TestClient.moveTo(id: RecurringOperationId, monthDay: Int) {
        val old = rules.observeRecurringOperation(id).first()!!
        val new = old.rule.copy(monthDay = monthDay)
        val kept = ScheduleChange.waiting(old, new, rules.observeHandled().first(), today)
        rules.update(id, old.toInput().copy(rule = new, trackFrom = ScheduleChange.trackFrom(old, new, rules.observeHandled().first(), today)), keepWaiting = kept)
    }

    /** As 1.3.2 writes it while nothing of the rule was posted. */
    private suspend fun TestClient.moveAsBefore(id: RecurringOperationId, monthDay: Int) {
        val old = rules.observeRecurringOperation(id).first()!!
        rules.update(id, old.toInput().copy(rule = old.rule.copy(monthDay = monthDay)))
    }

    private suspend fun settle() {
        owner.engine.sync()
        member.engine.sync()
        owner.engine.sync()
        owner.rules.settleKept(today)
        owner.engine.sync()
        member.engine.sync()
    }

    private suspend fun TestClient.waiting(): List<LocalDate> =
        RecurringPlan.expected(rules.observeRecurringOperations().first(), rules.observeHandled().first(), today).map { it.date }

    @Test
    fun `WHEN both phones change the schedule offline EXPECT the payment waiting once on both`() = runBlocking {
        // Prepare
        val id = rent()
        val expected = listOf(listOf(due), listOf(due))

        // Do
        owner.advance(1)
        owner.moveTo(id, 5)
        member.advance(2)
        member.moveTo(id, 10)
        settle()
        val actual = listOf(owner.waiting(), member.waiting())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the schedule changed on one phone only EXPECT the payment waiting once on the old one`() = runBlocking {
        // Prepare
        val id = rent()
        val expected = listOf(listOf(due), listOf(due))

        // Do
        owner.advance(1)
        owner.moveTo(id, 5)
        settle()
        val actual = listOf(owner.waiting(), member.waiting())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the old phone posted the payment offline EXPECT it waiting nowhere`() = runBlocking {
        // Prepare
        val id = rent()
        val account = owner.accounts.observeAccounts().first().single().id
        val expected = listOf(emptyList<LocalDate>(), emptyList())

        // Do
        owner.advance(1)
        owner.moveTo(id, 5)
        member.advance(2)
        member.rules.post(id, due, OperationInput(today, details(account), null, emptySet()))
        settle()
        val actual = listOf(owner.waiting(), member.waiting())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the old phone changed the schedule after the new one, both offline EXPECT the payment waiting once`() = runBlocking {
        // Prepare
        val id = rent()
        val expected = listOf(listOf(due), listOf(due))

        // Do
        owner.advance(1)
        owner.moveTo(id, 5)
        member.advance(2)
        member.moveAsBefore(id, 10)
        settle()
        val actual = listOf(owner.waiting(), member.waiting())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the old phone changed the schedule before the new one, both offline EXPECT the payment waiting once`() = runBlocking {
        // Prepare
        val id = rent()
        val expected = listOf(listOf(due), listOf(due))

        // Do
        member.advance(1)
        member.moveAsBefore(id, 10)
        owner.advance(2)
        owner.moveTo(id, 5)
        settle()
        val actual = listOf(owner.waiting(), member.waiting())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one phone took the change back and the other posted the kept payment, both offline EXPECT it waiting nowhere`() = runBlocking {
        // Prepare
        val id = rent()
        val account = owner.accounts.observeAccounts().first().single().id
        val before = owner.rules.observeRecurringOperation(id).first()!!.toInput()
        owner.advance(1)
        owner.moveTo(id, 5)
        settle()
        val expected = listOf(emptyList<LocalDate>(), emptyList())

        // Do
        owner.advance(2)
        owner.rules.update(id, before)
        owner.rules.delete(ScheduleChange.keptId(id, due))
        member.advance(3)
        member.rules.post(ScheduleChange.keptId(id, due), due, OperationInput(today, details(account), null, emptySet()))
        settle()
        val actual = listOf(owner.waiting(), member.waiting())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN both phones settle one doubled payment offline EXPECT it waiting once`() = runBlocking {
        // Prepare
        val id = rent()
        owner.advance(1)
        owner.moveTo(id, 5)
        member.advance(2)
        member.moveAsBefore(id, 10)
        listOf(owner, member, owner).forEach { it.engine.sync() }
        val expected = listOf(listOf(due), listOf(due))

        // Do
        owner.rules.settleKept(today)
        member.rules.settleKept(today)
        listOf(owner, member, owner).forEach { it.engine.sync() }
        val actual = listOf(owner.waiting(), member.waiting())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the posting of a payment settled after a sync is deleted EXPECT it waiting once on both`() = runBlocking {
        // Prepare
        val id = rent()
        val account = owner.accounts.observeAccounts().first().single().id
        val before = owner.rules.observeRecurringOperation(id).first()!!.toInput()
        owner.advance(1)
        owner.moveTo(id, 5)
        settle()
        owner.advance(2)
        owner.rules.update(id, before)
        owner.rules.delete(ScheduleChange.keptId(id, due))
        member.advance(3)
        val posted = member.rules.post(ScheduleChange.keptId(id, due), due, OperationInput(today, details(account), null, emptySet()))
        settle()
        val expected = listOf(listOf(due), listOf(due))

        // Do
        member.advance(4)
        member.get<OperationRepository>().delete(posted)
        settle()
        val actual = listOf(owner.waiting(), member.waiting())

        // Check
        assertEquals(expected, actual)
    }
}
