package app.moneta.core.budget

import app.moneta.core.model.budget.AllocationChange
import app.moneta.core.model.budget.BudgetAllocation
import app.moneta.core.model.budget.BudgetAllocationId
import app.moneta.core.model.budget.BudgetSettings
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.EnvelopeRelease
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.common.shareLatest
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.rate.ExchangeRate
import app.moneta.core.model.recurring.PlannedView
import app.moneta.core.model.recurring.RecurringPlanner
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.BudgetRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.SettingsRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minus
import kotlinx.datetime.plusMonth
import kotlinx.datetime.yearMonth
import kotlin.time.Instant
import kotlin.uuid.Uuid

sealed interface BudgetSnapshot {
    data class NotConfigured(val missingMainCurrency: Boolean, val missingStartMonth: Boolean) : BudgetSnapshot
    data class Ready(
        val month: BudgetMonth,
        val expectedIncome: ExpectedIncome = ExpectedIncome.NONE,
        /** [BudgetLedger.uncategorized]: the same for every month, from the start through today. */
        val uncategorized: List<BreakdownLine.OperationLine> = emptyList(),
        /** The three months before [month], the oldest first, from the same calculation. */
        val previous: List<BudgetMonth> = emptyList(),
    ) : BudgetSnapshot
}

/**
 * Reads the budget from the user's input and changes it only by explicit actions:
 * nothing is allocated automatically.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BudgetService(
    private val settings: SettingsRepository,
    private val accounts: AccountRepository,
    private val categories: CategoryRepository,
    private val operations: OperationRepository,
    private val budget: BudgetRepository,
    private val rates: ExchangeRateRepository,
    private val expectedRecurring: ExpectedRecurringSource,
    private val recurringPlanner: RecurringPlanner,
    private val today: TodaySource,
    private val computeDispatcher: CoroutineDispatcher,
    private val shareScope: CoroutineScope = CoroutineScope(SupervisorJob() + computeDispatcher),
) : EnvelopeRelease {
    private val months = MutableStateFlow<Map<YearMonth, Lazy<Flow<BudgetSnapshot>>>>(emptyMap())

    /** Shared per month between all subscribers; `.first()` gives the last computed snapshot. For actions use [computeMonth]. */
    fun observeMonth(month: YearMonth): Flow<BudgetSnapshot> {
        months.update { if (month in it) it else it + (month to lazy { computeMonth(month).shareLatest(shareScope) }) }
        return months.value.getValue(month).value
    }

    /** [month] computed anew from the data as it is now, past the shared flow of [observeMonth]. */
    suspend fun latestMonth(month: YearMonth): BudgetSnapshot = computeMonth(month).first()

    private fun computeMonth(month: YearMonth): Flow<BudgetSnapshot> =
        settings.observeBudgetSettings().distinctUntilChanged().flatMapLatest { budgetSettings ->
            val mainCurrency = budgetSettings.mainCurrency
            val startMonth = budgetSettings.startMonth
            if (mainCurrency == null || startMonth == null) {
                flowOf(BudgetSnapshot.NotConfigured(mainCurrency == null, startMonth == null))
            } else {
                observeConfigured(mainCurrency, startMonth, month)
            }
        }

    /**
     * [month] as it would be with [typed] in place of its allocations, by the same calculator: amounts typed and not saved
     * yet move the free money, the envelopes and the group coverage the way they will once written.
     */
    fun observeTyped(month: YearMonth, typed: Flow<Map<CategoryId, Money>>): Flow<TypedBudget> =
        settings.observeBudgetSettings().distinctUntilChanged().flatMapLatest { budgetSettings ->
            val mainCurrency = budgetSettings.mainCurrency
            val startMonth = budgetSettings.startMonth
            if (mainCurrency == null || startMonth == null) {
                flowOf(TypedBudget(emptyMap(), BudgetSnapshot.NotConfigured(mainCurrency == null, startMonth == null)))
            } else {
                combine(observeInput(mainCurrency, startMonth), today.observeToday(), typed.distinctUntilChanged()) { input, day, amounts ->
                    input(day) to amounts
                }.conflate().map { (input, amounts) ->
                    val ledger = BudgetCalculator.calculate(input.with(month, amounts), month)
                    TypedBudget(amounts, BudgetSnapshot.Ready(ledger.month(month)))
                }
            }
        }.flowOn(computeDispatcher)

    private fun BudgetInput.with(month: YearMonth, amounts: Map<CategoryId, Money>): BudgetInput {
        if (amounts.isEmpty()) return this
        val known = allocations.filter { it.month == month }.map { it.categoryId }.toSet()
        val replaced = allocations.map { record -> amounts[record.categoryId]?.takeIf { record.month == month }?.let { record.copy(amount = it) } ?: record }
        val added = amounts.filterKeys { it !in known }.map { (categoryId, amount) -> BudgetAllocation(TYPED_ID, categoryId, month, amount, null, DRAFT_META) }
        return copy(allocations = replaced + added)
    }

    /** Health of the current calendar month; follows the day change, every edit and sync. One-shot read: `.first()`. */
    fun observeHealth(): Flow<BudgetHealth> =
        today.observeToday()
            .map { YearMonth(it.year, it.month) }
            .distinctUntilChanged()
            .flatMapLatest { observeMonth(it) }
            .map { it.toHealth() }
            .distinctUntilChanged()

    /** Operations without a category to sort out ([BudgetLedger.uncategorized]); empty while the budget is not started. */
    fun observeUncategorized(): Flow<List<BreakdownLine.OperationLine>> =
        today.observeToday()
            .map { YearMonth(it.year, it.month) }
            .distinctUntilChanged()
            .flatMapLatest { observeMonth(it) }
            .map { (it as? BudgetSnapshot.Ready)?.uncategorized.orEmpty() }
            .distinctUntilChanged()

    private fun observeInput(mainCurrency: CurrencyCode, startMonth: YearMonth): Flow<(LocalDate) -> BudgetInput> {
        val accountsFlow = accounts.observeAccounts(includeArchived = true)
        val ratesFlow = accountsFlow
            .map { list -> list.map { it.currency }.filter { it != mainCurrency }.toSet() }
            .distinctUntilChanged()
            .flatMapLatest { currencies -> observeRates(currencies, mainCurrency) }
        return combine(
            accountsFlow,
            categories.observeCategories(includeArchived = true),
            operations.observeOperations(),
            budget.observeAllocations(ALLOCATIONS_FROM, ALLOCATIONS_TO),
            ratesFlow,
        ) { accountList, categoryList, operationList, allocationList, rateList ->
            { day: LocalDate ->
                BudgetInput(
                    mainCurrency = mainCurrency,
                    startMonth = startMonth,
                    accounts = accountList,
                    categories = categoryList,
                    operations = operationList,
                    allocations = allocationList,
                    rates = RateTable(rateList, mainCurrency),
                    today = day,
                )
            }
        }
    }

    /**
     * [month] as it is and as it would be once [change] is saved: the entry screen shows an envelope after the typed
     * amount. `null` while the budget is not configured. Counted by the same calculator as [observeMonth], so the figure
     * does not move after saving; a draft dated after today counts nothing, as in the budget itself.
     */
    fun observeDraft(month: YearMonth, change: Flow<DraftChange>): Flow<DraftBudget?> =
        settings.observeBudgetSettings().distinctUntilChanged().flatMapLatest { budgetSettings ->
            val mainCurrency = budgetSettings.mainCurrency
            val startMonth = budgetSettings.startMonth
            if (mainCurrency == null || startMonth == null) {
                flowOf(null)
            } else {
                val before = combine(observeInput(mainCurrency, startMonth), today.observeToday()) { input, day -> input(day) }
                    .conflate()
                    .map { input -> input to BudgetCalculator.calculate(input, month).month(month, emptyList()) }
                combine(before, change.distinctUntilChanged()) { (input, base), next -> Triple(input, base, next) }
                    .conflate()
                    .map { (input, base, next) -> draftBudget(input, base, month, next) }
            }
        }.flowOn(computeDispatcher)

    private fun draftBudget(input: BudgetInput, base: BudgetMonth, month: YearMonth, change: DraftChange): DraftBudget {
        if (change == DraftChange.NONE) return DraftBudget(base, base, draftWithoutRate = false)
        val draft = change.added?.let { added ->
            Operation(DRAFT_ID, added.date, added.details, added.comment, added.tagIds, null, null, null, DRAFT_META)
        }
        val changed = input.copy(operations = input.operations.filter { it.id != change.removed } + listOfNotNull(draft))
        val after = BudgetCalculator.calculate(changed, month).month(month, emptyList())
        val withoutRate = draft != null &&
            after.warnings.any { it is BudgetWarning.MissingRateForOperation && it.operationId == DRAFT_ID }
        return DraftBudget(base, after, withoutRate)
    }

    /**
     * Envelopes below zero in every month from the budget start to the current one: the current month as it is now,
     * past ones at their end. Values are the available money after group coverage, as the budget list shows it. Empty
     * while the budget is not configured. One calculation for all months.
     */
    fun observeOverspent(): Flow<Map<YearMonth, Map<CategoryId, Money>>> =
        settings.observeBudgetSettings().distinctUntilChanged().flatMapLatest { budgetSettings ->
            val mainCurrency = budgetSettings.mainCurrency
            val startMonth = budgetSettings.startMonth
            if (mainCurrency == null || startMonth == null) {
                flowOf(emptyMap())
            } else {
                combine(observeInput(mainCurrency, startMonth), today.observeToday()) { input, day -> input(day) }
                    .conflate()
                    .map { input -> overspent(input) }
            }
        }.distinctUntilChanged().flowOn(computeDispatcher)

    private fun overspent(input: BudgetInput): Map<YearMonth, Map<CategoryId, Money>> {
        val current = input.today.yearMonth
        if (current < input.startMonth) return emptyMap()
        val ledger = BudgetCalculator.calculate(input, current)
        val result = LinkedHashMap<YearMonth, Map<CategoryId, Money>>()
        var month = input.startMonth
        while (month <= current) {
            val envelopes = (ledger.month(month) as? BudgetMonth.Active)?.envelopes.orEmpty()
            val below = envelopes.filter { it.isOverspent }.associate { it.categoryId to it.available.total }
            if (below.isNotEmpty()) result[month] = below
            month = month.plusMonth()
        }
        return result
    }

    private fun observeConfigured(mainCurrency: CurrencyCode, startMonth: YearMonth, month: YearMonth): Flow<BudgetSnapshot> {
        val inputOnDay = observeInput(mainCurrency, startMonth)
        val awaited = recurringPlanner.observe { month.lastDay }.distinctUntilChanged()
        val expectedFlow = expectedRecurring.observeExpected(month).distinctUntilChanged()
        return combine(inputOnDay, today.observeToday(), expectedFlow, awaited) { input, day, exp, planned ->
            MonthInputs(input, day, exp, planned)
        }.conflate().map { (input, day, expected, planned) ->
            val built = input(day)
            val ledger = BudgetCalculator.calculate(built, month)
            BudgetSnapshot.Ready(
                ledger.month(month, expected),
                ExpectedIncomeCalculator.calculate(built, month, planned.expected),
                ledger.uncategorized(),
                (PREVIOUS_MONTHS downTo 1).map { ledger.month(month.minus(it, DateTimeUnit.MONTH)) },
            ) as BudgetSnapshot
        }.flowOn(computeDispatcher)
    }

    private fun observeRates(currencies: Set<CurrencyCode>, mainCurrency: CurrencyCode): Flow<List<ExchangeRate>> {
        if (currencies.isEmpty()) return flowOf(emptyList())
        val flows = currencies.flatMap { currency ->
            listOf(
                rates.observeRates(currency, mainCurrency, RATES_FROM, RATES_TO),
                rates.observeRates(mainCurrency, currency, RATES_FROM, RATES_TO),
            )
        }
        return combine(flows) { lists -> lists.flatMap { it } }
    }

    /** Writes of allocations; [move], [edit], [revert] and [release] read the current amounts before writing, so they must not interleave. */
    private val writeLock = Mutex()

    /** Sets the allocated amount of the envelope as typed by the user. */
    suspend fun setAllocated(categoryId: CategoryId, month: YearMonth, amount: Money) = writeLock.withLock {
        val config = requireConfigured(month)
        requireMainCurrency(amount, config)
        budget.setAllocations(listOf(AllocationChange(categoryId, month, amount)))
    }

    /**
     * Writes several envelopes of [month] in one transaction. [change] gets the allocations as they are in the budget and
     * returns the new amounts of the envelopes it changes; an envelope without a record has zero. Only amounts that differ
     * are written; if [change] throws, nothing is.
     */
    suspend fun edit(month: YearMonth, change: (Map<CategoryId, Money>) -> Map<CategoryId, Money>): AllocationEdit =
        writeLock.withLock {
            val config = requireConfigured(month)
            val current = budget.observeAllocations(month, month).first().associate { it.categoryId to it.amount }
            val changes = change(current).mapNotNull { (categoryId, after) ->
                requireMainCurrency(after, config)
                val before = current[categoryId] ?: Money.zero(config.mainCurrency)
                if (after == before) null else AllocationEdit.Change(categoryId, month, before, after)
            }
            write(AllocationEdit(changes))
        }

    /**
     * Puts back the amounts of [edit] in the envelopes that still hold what it wrote; one changed since keeps its amount.
     * With [whole] it is all or nothing: a single envelope changed since and nothing is written.
     */
    suspend fun revert(edit: AllocationEdit, whole: Boolean = false) = writeLock.withLock {
        val current = edit.changes.map { it.month }.distinct()
            .flatMap { budget.observeAllocations(it, it).first() }
            .associate { (it.categoryId to it.month) to it.amount }
        val kept = edit.changes.filter { (current[it.categoryId to it.month] ?: Money.zero(it.after.currency)) == it.after }
        if (kept.isEmpty() || (whole && kept.size != edit.changes.size)) {
            throw DomainException.Conflict("Allocations were changed since")
        }
        budget.setAllocations(kept.map { AllocationChange(it.categoryId, it.month, it.before) })
    }

    /**
     * Moves [amount] of [month] from one envelope to another in one transaction; `null` is «Свободные»: from it the
     * receiver's allocation grows, to it the source's allocation shrinks. The source may go below zero.
     */
    suspend fun move(from: CategoryId?, to: CategoryId?, month: YearMonth, amount: Money): AllocationEdit = writeLock.withLock {
        if (from == to) throw DomainException.InvalidInput("Move ends must differ")
        val config = requireConfigured(month)
        requireMainCurrency(amount, config)
        if (amount.amountMinor <= 0) throw DomainException.InvalidInput("Amount must be positive")
        val current = budget.observeAllocations(month, month).first()
        fun change(categoryId: CategoryId, delta: Long): AllocationEdit.Change {
            val existing = current.firstOrNull { it.categoryId == categoryId }?.amount ?: Money.zero(config.mainCurrency)
            if (existing.currency != config.mainCurrency) {
                throw DomainException.Conflict("Allocation of $categoryId in $month is in ${existing.currency}")
            }
            return AllocationEdit.Change(categoryId, month, existing, Money(existing.amountMinor + delta, config.mainCurrency))
        }
        write(AllocationEdit(listOfNotNull(from?.let { change(it, -amount.amountMinor) }, to?.let { change(it, amount.amountMinor) })))
    }

    /**
     * Returns the money of the envelope to «Свободные»: lowers the allocation of the current month (not before the
     * budget start) by the positive available amount and zeroes the allocations of later months. Past months and an
     * overspent envelope are left as they are. One transaction, the same allocation records as [setAllocated].
     */
    override suspend fun releaseToFree(categoryId: CategoryId) {
        release(categoryId)
    }

    /** [releaseToFree] that tells what it wrote, for [revert]. */
    suspend fun release(categoryId: CategoryId): AllocationEdit = writeLock.withLock {
        val config = settings.observeBudgetSettings().first()
        val mainCurrency = config.mainCurrency
        val startMonth = config.startMonth
        if (mainCurrency == null || startMonth == null) return@withLock AllocationEdit(emptyList())
        val day = today.observeToday().first()
        val month = maxOf(YearMonth(day.year, day.month), startMonth)
        val envelope = ((computeMonth(month).first() as? BudgetSnapshot.Ready)?.month as? BudgetMonth.Active)
            ?.envelopes?.firstOrNull { it.categoryId == categoryId }
        val records = budget.observeAllocations(month, ALLOCATIONS_TO).first().filter { it.categoryId == categoryId }
        val changes = mutableListOf<AllocationEdit.Change>()
        val available = envelope?.available?.total?.amountMinor ?: 0
        if (envelope != null && available > 0) {
            val before = records.firstOrNull { it.month == month }?.amount ?: Money.zero(mainCurrency)
            val after = Money(envelope.allocated.total.amountMinor - available, mainCurrency)
            changes += AllocationEdit.Change(categoryId, month, before, after)
        }
        records.filter { it.month > month && it.amount.amountMinor != 0L }
            .forEach { changes += AllocationEdit.Change(categoryId, it.month, it.amount, Money(0, mainCurrency)) }
        write(AllocationEdit(changes))
    }

    private suspend fun write(edit: AllocationEdit): AllocationEdit {
        if (!edit.isEmpty) budget.setAllocations(edit.changes.map { AllocationChange(it.categoryId, it.month, it.after) })
        return edit
    }

    private suspend fun requireConfigured(month: YearMonth): Configured {
        val current: BudgetSettings = settings.observeBudgetSettings().first()
        val mainCurrency = current.mainCurrency
            ?: throw DomainException.InvalidInput("Main currency is not set")
        val startMonth = current.startMonth
            ?: throw DomainException.InvalidInput("Budget start month is not set")
        if (month < startMonth) {
            throw DomainException.InvalidInput("Month $month is before the budget start $startMonth")
        }
        return Configured(mainCurrency)
    }

    private fun requireMainCurrency(amount: Money, config: Configured) {
        if (amount.currency != config.mainCurrency) {
            throw DomainException.InvalidInput("Envelopes are in ${config.mainCurrency}, got ${amount.currency}")
        }
    }

    private class Configured(val mainCurrency: CurrencyCode)

    private data class MonthInputs(
        val input: (LocalDate) -> BudgetInput,
        val day: LocalDate,
        val expected: List<ExpectedRecurring>,
        val planned: PlannedView,
    )

    private companion object {
        const val PREVIOUS_MONTHS = 3
        val RATES_FROM = LocalDate(1900, 1, 1)
        val RATES_TO = LocalDate(2999, 12, 31)
        val ALLOCATIONS_FROM = YearMonth(1900, 1)
        val ALLOCATIONS_TO = YearMonth(2999, 12)
        val DRAFT_ID = OperationId(Uuid.NIL)
        val TYPED_ID = BudgetAllocationId(Uuid.NIL)
        val DRAFT_META = RecordMeta(Instant.DISTANT_PAST, Instant.DISTANT_PAST, null, AuthorId(Uuid.NIL))
    }
}
