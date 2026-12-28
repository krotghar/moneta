package app.moneta.sync.client

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.debt.DebtLedger
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.toInput
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.sync.client.engine.SyncStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlin.properties.Delegates
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private val AMD = CurrencyCode("AMD")
private val day = LocalDate(2026, 12, 1)

/** A payee deleted on one device (by hand or by a merge) while the other one, offline, gave it operations. */
class SyncUsedPayeeTest {
    private val server = TestServer()
    private val start = System.currentTimeMillis()
    private val owner = TestClient("owner", start)
    private val member = TestClient("member", start)
    private val fresh = TestClient("fresh", start)
    private var account: AccountId by Delegates.notNull()
    private var a: PayeeId by Delegates.notNull()
    private var b: PayeeId by Delegates.notNull()
    private var c: PayeeId by Delegates.notNull()

    /** What must be the same on every device: money, and nothing pointing at a payee the app does not show. */
    private data class Seen(
        val balance: Long?,
        val debts: Long,
        val withoutPayee: Int,
        val refusedEdits: List<String>,
        val problem: String?,
    )

    private val intact = Seen(balance = -100_000 - 30_000 - 1_000, debts = 130_000, withoutPayee = 0, refusedEdits = emptyList(), problem = null)

    @AfterTest
    fun tearDown() {
        listOf(owner, member, fresh).forEach { it.close() }
        server.close()
    }

    private suspend fun TestClient.operation(details: OperationDetails) = operations.create(OperationInput(day, details, null, emptySet()))

    /** A has a debt of 100 000, an expense and a rule; B has a debt of 30 000. */
    private suspend fun family() {
        account = owner.accounts.create(AccountInput("Card", AccountType.CARD, AMD, true, false, 0, day, null))
        a = owner.payees.create("Aram")
        b = owner.payees.create("Арам")
        c = owner.payees.create("Арам Г.")
        owner.operation(OperationDetails.Debt(account, 100_000, DebtDirection.GIVEN, a))
        owner.operation(OperationDetails.Expense(account, 1_000, null, a))
        owner.operation(OperationDetails.Debt(account, 30_000, DebtDirection.GIVEN, b))
        owner.get<RecurringOperationRepository>().create(
            RecurringOperationInput(OperationDetails.Expense(account, 2_000, null, a), null, RecurrenceRule(day, null, PeriodUnit.MONTH, 1, monthDay = 1)),
        )
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")
        member.engine.join(server.url, owner.engine.createInvite().code, "Member", "Tablet")
    }

    private suspend fun settle(ownerFirst: Boolean) {
        val order = if (ownerFirst) listOf(owner, member) else listOf(member, owner)
        repeat(2) { order.forEach { it.engine.sync() } }
        fresh.engine.join(server.url, owner.engine.createInvite().code, "Fresh", "New phone")
    }

    private suspend fun TestClient.seen(): Seen {
        val live = operations.observeOperations(OperationFilter()).first()
        val rules = get<RecurringOperationRepository>().observeRecurringOperations().first()
        val shown = payees.observePayees().first()
        val ids = shown.map { it.id }.toSet()
        val people = DebtLedger.people(live, mapOf(account to AMD), shown, day)
        val refused = buildList {
            live.forEach { attempt("operation") { operations.update(it.id, OperationInput(it.date, it.details, "edited", it.tagIds)) } }
            rules.forEach { attempt("rule") { get<RecurringOperationRepository>().update(it.id, it.toInput().copy(comment = "edited")) } }
        }
        return Seen(
            balance = accounts.observeBalances(asOf = day).first().single { it.accountId == account }.balance.amountMinor,
            debts = people.sumOf { person -> person.balances.sumOf { it.saldoMinor } },
            withoutPayee = (live.map { it.details } + rules.map { it.details }).count { it.payeeId() !in ids },
            refusedEdits = refused,
            problem = (engine.status.value as? SyncStatus.Connected)?.problem?.toString(),
        )
    }

    private suspend fun MutableList<String>.attempt(what: String, edit: suspend () -> Unit) {
        try {
            edit()
        } catch (e: DomainException) {
            add("$what: ${e::class.simpleName}")
        }
    }

    private fun OperationDetails.payeeId(): PayeeId? = when (this) {
        is OperationDetails.Expense -> payeeId
        is OperationDetails.Income -> payeeId
        is OperationDetails.Debt -> counterpartyId
        is OperationDetails.Transfer -> null
    }

    private fun mergedApart(memberMerges: () -> Pair<PayeeId, PayeeId>, ownerLater: Boolean, ownerFirst: Boolean) = runBlocking {
        // Prepare
        family()
        val expected = listOf(intact, intact, intact)

        // Do
        owner.advance(if (ownerLater) 2 else 1)
        owner.payees.merge(a, b)
        member.advance(if (ownerLater) 1 else 2)
        memberMerges().let { (from, into) -> member.payees.merge(from, into) }
        settle(ownerFirst)
        val actual = listOf(owner, member, fresh).map { it.seen() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN A merged into B and B into C later EXPECT money and payees intact everywhere`() =
        mergedApart({ b to c }, ownerLater = false, ownerFirst = true)

    @Test
    fun `WHEN A merged into B and B into C later, synced first EXPECT money and payees intact everywhere`() =
        mergedApart({ b to c }, ownerLater = false, ownerFirst = false)

    @Test
    fun `WHEN B merged into C and A into B later EXPECT money and payees intact everywhere`() =
        mergedApart({ b to c }, ownerLater = true, ownerFirst = true)

    @Test
    fun `WHEN B merged into C, synced first, and A into B later EXPECT money and payees intact everywhere`() =
        mergedApart({ b to c }, ownerLater = true, ownerFirst = false)

    @Test
    fun `WHEN A merged into B and B into A later EXPECT money and payees intact everywhere`() =
        mergedApart({ b to a }, ownerLater = false, ownerFirst = true)

    @Test
    fun `WHEN B merged into A, synced first, and A into B later EXPECT money and payees intact everywhere`() =
        mergedApart({ b to a }, ownerLater = true, ownerFirst = false)

    private fun deletedApart(details: (PayeeId) -> OperationDetails, extra: Seen, ownerFirst: Boolean) = runBlocking {
        // Prepare
        family()
        val expected = listOf(extra, extra, extra)

        // Do
        owner.advance(1)
        owner.payees.delete(c)
        member.advance(2)
        member.operation(details(c))
        settle(ownerFirst)
        val actual = listOf(owner, member, fresh).map { it.seen() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee deleted while the other device lends to it EXPECT the debt seen everywhere`() = deletedApart(
        { OperationDetails.Debt(account, 7_000, DebtDirection.GIVEN, it) },
        intact.copy(balance = -138_000, debts = 137_000),
        ownerFirst = true,
    )

    @Test
    fun `WHEN payee deleted while the other device, synced first, pays it EXPECT the payee seen everywhere`() = deletedApart(
        { OperationDetails.Expense(account, 7_000, null, it) },
        intact.copy(balance = -138_000),
        ownerFirst = false,
    )
}
