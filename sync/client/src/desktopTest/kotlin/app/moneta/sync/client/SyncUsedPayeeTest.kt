package app.moneta.sync.client

import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.AnalyticsService
import app.moneta.core.analytics.AnalyticsState
import app.moneta.core.analytics.report.capital
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.budget.NoExpectedRecurring
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.budget.AllocationChange
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.ExternalSource
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.debt.DebtLedger
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.toInput
import app.moneta.core.model.repository.BudgetRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.sync.client.engine.SyncStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.serialization.json.JsonPrimitive
import org.koin.dsl.module
import kotlin.properties.Delegates
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private val AMD = CurrencyCode("AMD")
private val day = LocalDate(2026, 12, 1)
private val month = YearMonth(2026, 12)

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
    private var loans: CategoryId by Delegates.notNull()

    /** What must be the same on every device: money, and nothing pointing at a payee the app does not show. */
    private data class Seen(
        val balance: Long?,
        val debts: Long,
        val debtsInCapital: Long,
        val envelope: Long,
        val withoutPayee: Int,
        val refusedEdits: List<String>,
        val problem: String?,
    )

    private val intact = Seen(
        balance = -100_000 - 30_000 - 1_000, debts = 130_000, debtsInCapital = 130_000, envelope = 100_000, withoutPayee = 0,
        refusedEdits = emptyList(), problem = null,
    )

    @AfterTest
    fun tearDown() {
        listOf(owner, member, fresh).forEach { it.close() }
        server.close()
    }

    private suspend fun TestClient.operation(details: OperationDetails) = operations.create(OperationInput(day, details, null, emptySet()))

    /** A has a debt of 100 000 from an envelope of 200 000, an expense and a rule; B has a debt of 30 000. */
    private suspend fun family(ref: ExternalRef? = null) {
        owner.get<SettingsRepository>().setMainCurrency(AMD)
        owner.get<SettingsRepository>().setBudgetStartMonth(month)
        loans = owner.categories.create(CategoryInput(null, "Loans", CategoryKind.EXPENSE, archived = false, color = null, icon = null))
        owner.get<BudgetRepository>().setAllocations(listOf(AllocationChange(loans, month, Money(200_000, AMD))))
        account = owner.accounts.create(AccountInput("Card", AccountType.CARD, AMD, true, false, 0, day, null))
        a = owner.payees.create("Aram", ref)
        b = owner.payees.create("Арам")
        c = owner.payees.create("Арам Г.")
        owner.operation(OperationDetails.Debt(account, 100_000, DebtDirection.GIVEN, a, loans))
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
        val (envelope, debtsInCapital) = figures()
        val refused = buildList {
            live.forEach { attempt("operation") { operations.update(it.id, OperationInput(it.date, it.details, "edited", it.tagIds)) } }
            rules.forEach { attempt("rule") { get<RecurringOperationRepository>().update(it.id, it.toInput().copy(comment = "edited")) } }
        }
        return Seen(
            balance = accounts.observeBalances(asOf = day).first().single { it.accountId == account }.balance.amountMinor,
            debts = people.sumOf { person -> person.balances.sumOf { it.saldoMinor } },
            debtsInCapital = debtsInCapital,
            envelope = envelope,
            withoutPayee = (live.map { it.details } + rules.map { it.details }).count { it.payeeId() !in ids },
            refusedEdits = refused,
            problem = (engine.status.value as? SyncStatus.Connected)?.problem?.toString(),
        )
    }

    /** What is left of the envelope of the debt, and the debts of the capital report. */
    private suspend fun TestClient.figures(): Pair<Long, Long> {
        koin.loadModules(
            listOf(
                module {
                    single { BudgetService(get(), get(), get(), get(), get(), get(), NoExpectedRecurring, get(), get(), Dispatchers.Default) }
                    single { AnalyticsService(get(), get(), get(), get(), get(), get(), get(), get(), get(), Dispatchers.Default) }
                },
            ),
        )
        val budget = (get<BudgetService>().observeMonth(month).first() as BudgetSnapshot.Ready).month as BudgetMonth.Active
        val book = (get<AnalyticsService>().observeBook().first() as AnalyticsState.Ready).book
        return budget.envelopes.single { it.categoryId == loans }.available.total.amountMinor to
            book.capital(AnalyticsPeriod.Month(month)).composition.debts.amountMinor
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
        intact.copy(balance = -138_000, debts = 137_000, debtsInCapital = 137_000),
        ownerFirst = true,
    )

    @Test
    fun `WHEN payee deleted while the other device, synced first, pays it EXPECT the payee seen everywhere`() = deletedApart(
        { OperationDetails.Expense(account, 7_000, null, it) },
        intact.copy(balance = -138_000),
        ownerFirst = false,
    )

    @Test
    fun `WHEN payee left with operations renamed and deleted on one device EXPECT the name on both and the deletion refused`() = runBlocking {
        // Prepare
        family()
        owner.advance(1)
        owner.payees.merge(a, b)
        member.advance(2)
        member.payees.merge(b, c)
        settle(ownerFirst = true)
        val expected = List(3) { setOf("Арам старший", "Арам Г.") to "Conflict" }

        // Do
        member.advance(3)
        member.payees.rename(b, "Арам старший")
        member.engine.sync()
        val actual = listOf(owner, member, fresh).map { device ->
            device.engine.sync()
            val refused = buildList { attempt("delete") { device.payees.delete(b) } }.single()
            device.payees.observePayees().first().map { it.name }.toSet() to refused.substringAfter(": ")
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee left with operations merged once more EXPECT it gone and money intact everywhere`() = runBlocking {
        // Prepare
        family()
        owner.advance(1)
        owner.payees.merge(a, b)
        member.advance(2)
        member.payees.merge(b, c)
        settle(ownerFirst = true)
        val expected = List(3) { setOf(c) to intact }

        // Do
        owner.advance(3)
        owner.payees.merge(b, c)
        owner.engine.sync()
        val actual = listOf(owner, member, fresh).map { device ->
            device.engine.sync()
            device.payees.observePayees().first().map { it.id }.toSet() to device.seen()
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN A with an import key merged into B and into C, and B into C, EXPECT one key and money intact everywhere`() = runBlocking {
        // Prepare
        val ref = ExternalRef(ExternalSource.ZENMONEY, "m-1")
        family(ref)
        val third = TestClient("third", start)
        third.use {
            third.engine.join(server.url, owner.engine.createInvite().code, "Third", "Phone 3")
            val devices = listOf(owner, member, third)
            val expected = List(4) { intact to 1 }

            // Do
            owner.advance(1)
            owner.payees.merge(a, b)
            member.advance(2)
            member.payees.merge(a, c)
            third.advance(3)
            third.payees.merge(b, c)
            repeat(3) { devices.forEach { it.engine.sync() } }
            fresh.engine.join(server.url, owner.engine.createInvite().code, "Fresh", "New phone")
            val actual = (devices + fresh).map { device ->
                val holders = device.syncedState().count { it.fields["externalId"] == JsonPrimitive(ref.id) }
                device.seen() to holders
            }

            // Check
            assertEquals(expected, actual)
        }
    }

    /** B is deleted with the debt of A; the owner merges C into it while the member merges it into D. */
    private fun revivedWhileMerged(memberLater: Boolean) = runBlocking {
        // Prepare
        family()
        val d = owner.payees.create("Арам Д.")
        owner.engine.sync()
        member.engine.sync()
        owner.advance(1)
        owner.payees.merge(a, b)
        member.advance(2)
        member.payees.merge(b, c)
        repeat(2) { listOf(owner, member).forEach { it.engine.sync() } }
        val expected = List(3) { intact }

        // Do
        // Less than five minutes ahead of the server in all: later stamps are pulled back to its time.
        owner.advance(if (memberLater) 2 else 3)
        owner.payees.merge(c, b)
        member.advance(if (memberLater) 2 else 1)
        member.payees.merge(b, d)
        settle(ownerFirst = memberLater)
        val devices = listOf(owner, member, fresh)
        val lists = devices.map { device -> device.payees.observePayees().first().map { it.id } }
        val actual = devices.map { it.seen() }

        // Check
        assertEquals(expected to 1, actual to lists.distinct().size)
    }

    @Test
    fun `WHEN payee revived by a merge and merged further later EXPECT devices agree and money intact`() = revivedWhileMerged(memberLater = true)

    @Test
    fun `WHEN payee merged further and revived by a merge later EXPECT devices agree and money intact`() = revivedWhileMerged(memberLater = false)

    @Test
    fun `WHEN payee revived by a merge and the merge taken back EXPECT it live and then deleted as before on every device`() = runBlocking {
        // Prepare
        family()
        owner.advance(1)
        owner.payees.merge(a, b)
        member.advance(2)
        member.payees.merge(b, c)
        settle(ownerFirst = true)
        suspend fun deletedAt() = listOf(owner, member, fresh).map { device ->
            device.engine.sync()
            device.database.payeeQueries.selectByIdIncludingDeleted(b.value.toString()).executeAsOne().deleted_at
        }
        val before = deletedAt()
        val expected = listOf(List(3) { null }, before) to 1

        // Do
        owner.advance(1)
        val merge = owner.payees.merge(c, b)
        val merged = deletedAt()
        owner.advance(1)
        owner.payees.unmerge(merge)
        val actual = listOf(merged, deletedAt()) to before.filterNotNull().distinct().size

        // Check
        assertEquals(expected, actual)
    }
}
