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
import app.moneta.core.model.account.goal.SavingsGoalInput
import app.moneta.core.model.budget.AllocationChange
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.debt.DebtLedger
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.rate.ExchangeRateInput
import app.moneta.core.model.rate.RateSource
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.toInput
import app.moneta.core.model.repository.BudgetRepository
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.model.tag.TagId
import app.moneta.core.model.tag.TagInput
import app.moneta.sync.client.engine.SyncStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import org.koin.dsl.module
import kotlin.properties.Delegates
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val november = YearMonth(2026, 11)
private val december = YearMonth(2026, 12)
private val january = YearMonth(2027, 1)
private val opened = LocalDate(2026, 11, 5)
private val day = LocalDate(2026, 12, 1)

class SyncDeadAccountTest : DeadAccountScenarios(ownerFirst = true)

class SyncDeadAccountReversedTest : DeadAccountScenarios(ownerFirst = false)

/** An account, a category or a tag deleted on one device while the other one, offline, writes to it. [ownerFirst]: who deleted syncs first. */
abstract class DeadAccountScenarios(private val ownerFirst: Boolean) {
    private val server = TestServer()
    private val start = System.currentTimeMillis()
    private val owner = TestClient("owner", start)
    private val member = TestClient("member", start)
    private val fresh = TestClient("fresh", start)
    private var card: AccountId by Delegates.notNull()
    private var dead: AccountId by Delegates.notNull()
    private var food: CategoryId by Delegates.notNull()
    private var gifts: CategoryId by Delegates.notNull()
    private var tag: TagId by Delegates.notNull()
    private var person: PayeeId by Delegates.notNull()

    /** The money of a device, and what it refuses to do. */
    private data class Seen(
        val accounts: Map<String, Long>,
        val people: Map<String, Long>,
        val capital: String,
        val pastCapital: Long,
        /** Of November, December and January. */
        val free: List<Long>,
        val envelopes: List<Map<String, Long>>,
        val goals: Int,
        val unnamed: Int,
        val refused: List<String>,
        val problem: String?,
    )

    @AfterTest
    fun tearDown() {
        listOf(owner, member, fresh).forEach { it.close() }
        server.close()
    }

    private suspend fun TestClient.write(details: OperationDetails, date: LocalDate = day, tags: Set<TagId> = emptySet()): OperationId =
        operations.create(OperationInput(date, details, null, tags))

    private suspend fun family(type: AccountType = AccountType.CASH, inBudget: Boolean = true, currency: CurrencyCode = AMD, startBalance: Long = 50_000) {
        owner.get<SettingsRepository>().setMainCurrency(AMD)
        owner.get<SettingsRepository>().setBudgetStartMonth(november)
        owner.get<ExchangeRateRepository>().upsert(ExchangeRateInput(LocalDate(2026, 11, 1), USD, AMD, FixedDecimal.parse("400"), RateSource.MANUAL))
        food = owner.categories.create(CategoryInput(null, "Food", CategoryKind.EXPENSE, archived = false, color = null, icon = null))
        gifts = owner.categories.create(CategoryInput(null, "Gifts", CategoryKind.EXPENSE, archived = false, color = null, icon = null))
        tag = owner.tags.create(TagInput("Trip", archived = false))
        owner.get<BudgetRepository>().setAllocations(listOf(AllocationChange(food, december, Money(20_000, AMD))))
        card = owner.accounts.create(AccountInput("Card", AccountType.CARD, AMD, true, false, 100_000, opened, null))
        dead = owner.accounts.create(AccountInput("Second", type, currency, inBudget, false, startBalance, opened, null))
        person = owner.payees.create("Aram")
        owner.write(OperationDetails.Expense(card, 1_000, food, null))
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")
        member.engine.join(server.url, owner.engine.createInvite().code, "Member", "Tablet")
    }

    private suspend fun settle() {
        val order = if (ownerFirst) listOf(owner, member) else listOf(member, owner)
        repeat(2) { order.forEach { it.engine.sync() } }
        fresh.engine.join(server.url, owner.engine.createInvite().code, "Fresh", "New phone")
    }

    private suspend fun TestClient.seen(): Seen {
        koin.loadModules(
            listOf(
                module {
                    single { BudgetService(get(), get(), get(), get(), get(), get(), NoExpectedRecurring, get(), get(), Dispatchers.Default) }
                    single { AnalyticsService(get(), get(), get(), get(), get(), get(), get(), get(), get(), Dispatchers.Default) }
                },
            ),
        )
        val shown = accounts.observeAccounts().first()
        val byId = shown.associateBy { it.id }
        val live = operations.observeOperations().first()
        val rules = get<RecurringOperationRepository>().observeRecurringOperations().first()
        val payeeList = payees.observePayees().first()
        val names = categories.observeCategories().first().associate { it.id to it.name }
        val tagIds = tags.observeTags().first().map { it.id }.toSet()
        val months = listOf(november, december, january).map { (get<BudgetService>().latestMonth(it) as BudgetSnapshot.Ready).month as BudgetMonth.Active }
        val book = (get<AnalyticsService>().observeBook().first() as AnalyticsState.Ready).book
        val parts = book.capital(AnalyticsPeriod.Month(december))
        val refused = buildList {
            live.forEach { attempt("${it.details.kind}") { operations.update(it.id, OperationInput(it.date, it.details, it.comment, it.tagIds)) } }
            rules.forEach { attempt("rule") { get<RecurringOperationRepository>().update(it.id, it.toInput()) } }
        }
        return Seen(
            accounts = accounts.observeBalances(asOf = LocalDate(2026, 12, 28)).first().associate { (byId[it.accountId]?.name ?: "?") to it.balance.amountMinor }.toSortedMap(),
            people = DebtLedger.people(live, shown.associate { it.id to it.currency }, payeeList, LocalDate(2026, 12, 28))
                .associate { it.name to it.balances.sumOf { balance -> balance.saldoMinor } },
            capital = parts.total.amountMinor.toString() + " = budget " + parts.composition.budgetAccounts.amount.amountMinor +
                " + off " + parts.composition.offBudget.sumOf { it.amount.amountMinor } + " + debts " + parts.composition.debts.amountMinor +
                " + loans " + parts.composition.loans.sumOf { it.amount.amountMinor },
            pastCapital = parts.points.single { it.month == november }.total.amountMinor,
            free = months.map { it.free.total.amountMinor },
            envelopes = months.map { month -> month.envelopes.associate { (names[it.categoryId] ?: "?") to it.available.total.amountMinor }.filterValues { it != 0L } },
            goals = get<SavingsGoalRepository>().observeGoals().first().count { it.accountId in byId },
            unnamed = (live.map { it.details } + rules.map { it.details }).sumOf { details -> details.accountIds().count { it !in byId } } +
                live.count { operation -> operation.tagIds.any { it !in tagIds } } +
                (live.map { it.details } + rules.map { it.details }).count { it.category()?.let { id -> id !in names } == true },
            refused = refused,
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

    private fun OperationDetails.accountIds(): List<AccountId> = when (this) {
        is OperationDetails.Expense -> listOf(accountId)
        is OperationDetails.Income -> listOf(accountId)
        is OperationDetails.Debt -> listOf(accountId)
        is OperationDetails.Transfer -> listOf(fromAccountId, toAccountId)
    }

    private fun OperationDetails.category(): CategoryId? = when (this) {
        is OperationDetails.Expense -> categoryId
        is OperationDetails.Income -> categoryId
        is OperationDetails.Debt -> categoryId
        is OperationDetails.Transfer -> categoryId
    }

    /** The one who wrote to the account keeps seeing what was there before the sync, and so does everyone. */
    private fun apart(
        type: AccountType = AccountType.CASH,
        inBudget: Boolean = true,
        currency: CurrencyCode = AMD,
        startBalance: Long = 50_000,
        prepare: suspend () -> Unit = {},
        remove: suspend () -> Unit = { owner.accounts.delete(dead) },
        write: suspend () -> Unit,
        expect: (written: Seen, deleted: Seen) -> Seen = { written, _ -> written },
    ) = runBlocking {
        // Prepare
        family(type, inBudget, currency, startBalance)
        prepare()
        repeat(2) { listOf(owner, member).forEach { it.engine.sync() } }

        // Do
        owner.advance(1)
        remove()
        val deleted = owner.seen()
        member.advance(2)
        write()
        val written = member.seen()
        settle()
        val actual = listOf(owner, member, fresh).map { it.seen() }

        // Check
        assertEquals(List(3) { expect(written, deleted) }, actual)
    }

    @Test
    fun `WHEN account deleted and an expense EXPECT money as the writer saw it everywhere`() = apart(write = { member.write(OperationDetails.Expense(dead, 1_500, food, null)) })

    @Test
    fun `WHEN account deleted and an expense of the past month EXPECT money as the writer saw it everywhere`() =
        apart(write = { member.write(OperationDetails.Expense(dead, 1_500, food, null), LocalDate(2026, 11, 20)) })

    @Test
    fun `WHEN account deleted and an income EXPECT money as the writer saw it everywhere`() = apart(write = { member.write(OperationDetails.Income(dead, 7_000, null, null)) })

    @Test
    fun `WHEN account deleted and a debt EXPECT money as the writer saw it everywhere`() = apart(write = { member.write(OperationDetails.Debt(dead, 9_000, DebtDirection.GIVEN, person, gifts)) })

    @Test
    fun `WHEN account deleted and a transfer to it EXPECT money as the writer saw it everywhere`() = apart(write = { member.write(OperationDetails.Transfer(card, 3_000, dead, 3_000, null)) })

    @Test
    fun `WHEN account deleted and a transfer from it EXPECT money as the writer saw it everywhere`() = apart(write = { member.write(OperationDetails.Transfer(dead, 3_000, card, 3_000, null)) })

    @Test
    fun `WHEN account deleted and a transfer to it in dollars EXPECT money as the writer saw it everywhere`() =
        apart(currency = USD, startBalance = 100, write = { member.write(OperationDetails.Transfer(card, 4_100, dead, 10, null)) })

    @Test
    fun `WHEN account deleted and a transfer from it in dollars EXPECT money as the writer saw it everywhere`() =
        apart(currency = USD, startBalance = 100, write = { member.write(OperationDetails.Transfer(dead, 10, card, 3_900, null)) })

    @Test
    fun `WHEN account deleted and an expense in dollars EXPECT money as the writer saw it everywhere`() =
        apart(currency = USD, startBalance = 100, write = { member.write(OperationDetails.Expense(dead, 5, food, null)) })

    @Test
    fun `WHEN account deleted and a rule EXPECT money as the writer saw it everywhere`() = apart(write = { member.rule(day, null) })

    @Test
    fun `WHEN account deleted and an operation of a future date EXPECT money as the writer saw it everywhere`() = apart(
        write = {
            val date = LocalDate(2027, 1, 15)
            val id = member.write(OperationDetails.Expense(dead, 2_000, food, null), date)
            member.get<RecurringOperationRepository>().plan(id, OperationInput(date, OperationDetails.Expense(dead, 2_000, food, null), null, emptySet()))
        },
    )

    private suspend fun TestClient.rule(from: LocalDate, count: Int?) = get<RecurringOperationRepository>().create(
        RecurringOperationInput(OperationDetails.Expense(dead, 2_000, food, null), null, RecurrenceRule(from, null, PeriodUnit.MONTH, 1, monthDay = 1, count = count)),
    )

    @Test
    fun `WHEN account deleted and a transfer to a deposit out of the budget EXPECT money as the writer saw it everywhere`() = apart(
        AccountType.DEPOSIT, inBudget = false, write = { member.write(OperationDetails.Transfer(card, 3_000, dead, 3_000, null)) },
    )

    @Test
    fun `WHEN account deleted and a transfer from a deposit out of the budget EXPECT money as the writer saw it everywhere`() = apart(
        AccountType.DEPOSIT, inBudget = false, write = { member.write(OperationDetails.Transfer(dead, 3_000, card, 3_000, null)) },
    )

    @Test
    fun `WHEN account deleted and a payment of a loan EXPECT money as the writer saw it everywhere`() = apart(
        AccountType.LOAN, inBudget = false, startBalance = -80_000,
        write = { member.write(OperationDetails.Transfer(card, 3_000, dead, 3_000, gifts)) },
    )

    @Test
    fun `WHEN account deleted and an expense from an account out of the budget EXPECT money as the writer saw it everywhere`() = apart(
        inBudget = false, write = { member.write(OperationDetails.Expense(dead, 1_500, null, null)) },
    )

    @Test
    fun `WHEN account deleted and a goal funded by a transfer EXPECT money as the writer saw it everywhere`() = apart(
        AccountType.DEPOSIT, inBudget = false,
        prepare = { owner.get<SavingsGoalRepository>().create(dead, SavingsGoalInput("Car", 90_000, null)) },
        write = {
            val goals = member.get<SavingsGoalRepository>()
            val id = member.write(OperationDetails.Transfer(card, 3_000, dead, 3_000, null))
            goals.link(id, day, goals.observeGoals().first().single().id)
        },
    )

    @Test
    fun `WHEN account deleted and only a goal funded by hand EXPECT account deleted everywhere`() = apart(
        AccountType.DEPOSIT, inBudget = false,
        write = {
            val goals = member.get<SavingsGoalRepository>()
            val id = goals.create(dead, SavingsGoalInput("Car", 90_000, null))
            goals.move(day, mapOf(id to 5_000L))
        },
        expect = { _, deleted -> deleted },
    )

    @Test
    fun `WHEN its old operations were deleted first and a new one written EXPECT the start balance and the new one`() {
        var old: OperationId? = null
        apart(
            prepare = { old = owner.write(OperationDetails.Expense(dead, 4_000, food, null), LocalDate(2026, 11, 10)) },
            remove = {
                owner.operations.delete(checkNotNull(old))
                owner.accounts.delete(dead)
            },
            write = { member.write(OperationDetails.Expense(dead, 1_500, food, null)) },
            // The old expense of 4 000 is deleted for good, only the account comes back.
            expect = { written, _ ->
                written.copy(
                    accounts = mapOf("Card" to 99_000L, "Second" to 48_500L), free = List(3) { 130_000L }, envelopes = listOf(emptyMap(), mapOf("Food" to 17_500L), mapOf("Food" to 17_500L)), pastCapital = 150_000,
                    capital = "147500 = budget 147500 + off 0 + debts 0 + loans 0",
                )
            },
        )
    }

    @Test
    fun `WHEN tag deleted and put on an expense EXPECT it seen everywhere`() = apart(
        remove = { owner.tags.delete(tag) }, write = { member.write(OperationDetails.Expense(card, 1_500, food, null), tags = setOf(tag)) },
    )

    /** Gifts had 6 000 in November. The category itself or its subcategory is deleted while the other device spends on it. */
    private fun spentOnDeleted(date: LocalDate, subcategory: Boolean, kind: (CategoryId) -> OperationDetails) {
        var target by Delegates.notNull<CategoryId>()
        apart(
            prepare = {
                target = if (subcategory) {
                    owner.get<BudgetRepository>().setAllocations(listOf(AllocationChange(gifts, november, Money(6_000, AMD))))
                    owner.categories.create(CategoryInput(gifts, "Birthday", CategoryKind.EXPENSE, archived = false, color = null, icon = null))
                } else {
                    gifts
                }
            },
            remove = { owner.categories.delete(target) },
            write = { member.write(kind(target), date) },
        )
    }

    private fun expense(category: CategoryId) = OperationDetails.Expense(card, 1_500, category, null)

    @Test
    fun `WHEN category deleted and an expense of the past month EXPECT envelopes as the writer saw them everywhere`() =
        spentOnDeleted(LocalDate(2026, 11, 20), subcategory = false, ::expense)

    @Test
    fun `WHEN category deleted and an expense of this month EXPECT envelopes as the writer saw them everywhere`() =
        spentOnDeleted(day, subcategory = false, ::expense)

    @Test
    fun `WHEN subcategory deleted and an expense of the past month EXPECT envelopes as the writer saw them everywhere`() =
        spentOnDeleted(LocalDate(2026, 11, 20), subcategory = true, ::expense)

    @Test
    fun `WHEN subcategory deleted and an expense of this month EXPECT envelopes as the writer saw them everywhere`() =
        spentOnDeleted(day, subcategory = true, ::expense)

    @Test
    fun `WHEN category deleted and a refund EXPECT it in the envelope everywhere`() =
        spentOnDeleted(day, subcategory = false) { OperationDetails.Income(card, 1_000, it, null) }

    @Test
    fun `WHEN subcategory deleted and a refund EXPECT it in the envelope everywhere`() =
        spentOnDeleted(LocalDate(2026, 11, 20), subcategory = true) { OperationDetails.Income(card, 1_000, it, null) }

    @Test
    fun `WHEN category deleted and money allocated EXPECT the envelope everywhere`() = apart(
        remove = { owner.categories.delete(gifts) },
        write = { member.get<BudgetRepository>().setAllocations(listOf(AllocationChange(gifts, december, Money(6_000, AMD)))) },
    )

    @Test
    fun `WHEN category deleted and a subcategory with an expense EXPECT both seen everywhere`() = apart(
        remove = { owner.categories.delete(gifts) },
        write = {
            val child = member.categories.create(CategoryInput(gifts, "Birthday", CategoryKind.EXPENSE, archived = false, color = null, icon = null))
            member.write(expense(child))
        },
    )

    @Test
    fun `WHEN category deleted and a rule EXPECT it seen everywhere`() = apart(
        remove = { owner.categories.delete(gifts) },
        write = {
            member.get<RecurringOperationRepository>()
                .create(RecurringOperationInput(expense(gifts), null, RecurrenceRule(day, null, PeriodUnit.MONTH, 1, monthDay = 1)))
        },
    )

    @Test
    fun `WHEN the last operation of a deleted account deleted and restored EXPECT account live and then deleted as before everywhere`() = runBlocking {
        // Prepare
        family()
        owner.advance(1)
        owner.accounts.delete(dead)
        member.advance(2)
        val id = member.write(OperationDetails.Expense(dead, 1_500, food, null))
        settle()
        val devices = listOf(owner, member, fresh)
        suspend fun state() = devices.map { device ->
            device.engine.sync()
            val row = device.database.accountQueries.selectByIdIncludingDeleted(dead.value.toString()).executeAsOne()
            row.deleted_at to device.accounts.observeBalances(asOf = null).first().singleOrNull { it.accountId == dead }?.balance?.amountMinor
        }
        val before = state()
        val expected = listOf(List(3) { null to 50_000L }, before) to List(3) { 48_500L }

        // Do
        member.advance(1)
        member.operations.delete(id)
        member.engine.sync()
        val kept = state()
        member.advance(1)
        member.operations.restore(id)
        member.engine.sync()
        val actual = listOf(kept, state()) to before.map { it.second }

        // Check
        assertEquals(expected, actual)
    }
}
