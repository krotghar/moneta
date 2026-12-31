package app.moneta.feature.operations.table

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.budget.Envelope
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.AuthorDirectory
import app.moneta.core.model.common.DefaultAccountPreference
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.operation.categoryId
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.recurring.PlannedOccurrence
import app.moneta.core.model.recurring.isOneTime
import app.moneta.core.model.recurring.PlannedView
import app.moneta.core.model.recurring.RecurringPlanner
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.tag.Tag
import app.moneta.core.model.tag.TagId
import app.moneta.core.rates.RateConverter
import app.moneta.core.rates.RatesCalendar
import app.moneta.feature.operations.feed.FeedRates
import app.moneta.feature.operations.feed.FeedRequests
import app.moneta.feature.operations.feed.FeedSearch
import app.moneta.feature.operations.table.line.LineDraft
import app.moneta.feature.operations.table.line.LineOptions
import app.moneta.feature.operations.table.logic.MonthSummary
import app.moneta.feature.operations.table.logic.PostWay
import app.moneta.feature.operations.table.logic.SelectionSummary
import app.moneta.feature.operations.table.logic.TableCounters
import app.moneta.feature.operations.table.logic.TableFilter
import app.moneta.feature.operations.table.logic.TableMatcher
import app.moneta.feature.operations.table.logic.TableMonths
import app.moneta.feature.operations.table.logic.TableRefs
import app.moneta.feature.operations.table.logic.TableRow
import app.moneta.feature.operations.table.logic.TableRowMapper
import app.moneta.feature.operations.table.logic.TableRows
import app.moneta.feature.operations.table.logic.TableSort
import app.moneta.feature.operations.table.logic.TableSortKey
import app.moneta.feature.operations.table.logic.TableTotals
import app.moneta.feature.operations.table.logic.TableView
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth
import kotlin.time.Clock

/** Everything the table can show, before any filter. */
internal class TableBase(
    val operations: TableRows,
    val planned: List<TableRow>,
    val expected: List<PlannedOccurrence>,
    /** Named by the budget and still without a category. */
    val uncategorizedIds: Set<OperationId>,
    val goalAccounts: Set<AccountId>,
    val goalOperations: Set<OperationId>,
    /** The budget has named what is to be sorted out, or failed to: until then «Разнести» may be empty for a moment. */
    val uncategorizedKnown: Boolean = true,
) {
    val refs: TableRefs get() = operations.refs
    val counters: TableCounters = TableCounters.of(uncategorizedIds, expected, refs.today)
    val months: ClosedRange<YearMonth> = TableMonths.range(operations.rows.minOfOrNull { it.date }, refs.today)

    /** Operations of a month, planned rows aside: the numbers of the month menu. */
    val monthCounts: Map<YearMonth, Int> by lazy(LazyThreadSafetyMode.NONE) {
        operations.rows.filter { !it.planned }.groupingBy { it.date.yearMonth }.eachCount()
    }

    fun row(key: String?): TableRow? =
        if (key == null) null else operations.rows.firstOrNull { it.key == key } ?: planned.firstOrNull { it.key == key }

    fun row(id: OperationId): TableRow? = operations.rows.firstOrNull { it.operation?.id == id }

    val allOperations: List<Operation> by lazy(LazyThreadSafetyMode.NONE) { operations.rows.mapNotNull { it.operation } }

    fun postWay(occurrence: PlannedOccurrence): PostWay = PostWay.of(occurrence, refs.accounts, refs.today, goalAccounts)

    /** The spending of the day; `null` without any. */
    fun dayTotal(date: LocalDate): String? =
        refs.sums.dayTotal(operations.rows.mapNotNull { row -> row.operation?.takeIf { it.date == date } }, refs.names.accounts)
}

internal sealed interface TableUiState {
    data object Loading : TableUiState

    class Content(
        val base: TableBase,
        val filter: TableFilter,
        val sort: TableSort,
        val rows: List<TableRow>,
        val totals: TableTotals,
        val search: FeedSearch,
        /** What «Разнести» shows under the other chips. */
        val toSortOut: Int = base.counters.uncategorized,
    ) : TableUiState {
        /** Rows whose date is written in full strength: the first ones of their day in a table sorted by date. */
        val firstOfDay: Set<String> = if (sort.key == TableSortKey.Date) firstOfDay(rows) else emptySet()

        /** No rows, and not because the budget has yet to name those of «Разнести». */
        val hasNothing: Boolean get() = rows.isEmpty() && (filter.view != TableView.Uncategorized || base.uncategorizedKnown)

        /** Something besides the month narrows the table: «Сбросить» is offered. */
        val hasChips: Boolean
            get() = filter.accountId != null || filter.categoryId != null || filter.kind != null || filter.tagId != null || filter.view != TableView.All

        private fun firstOfDay(rows: List<TableRow>): Set<String> = buildSet {
            rows.forEachIndexed { index, row ->
                val before = rows.getOrNull(index - 1)
                if (before == null || before.date != row.date || before.planned != row.planned) add(row.key)
            }
        }
    }
}

/** The operations of the wide layout: one subscription to all of them, filtered and sorted in memory. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class OperationsTableViewModel(
    private val operations: OperationRepository,
    accounts: AccountRepository,
    categories: CategoryRepository,
    payees: PayeeRepository,
    tags: TagRepository,
    settings: SettingsRepository,
    goals: SavingsGoalRepository,
    private val exchangeRates: ExchangeRateRepository,
    private val rateConverter: RateConverter,
    private val clock: Clock,
    planner: RecurringPlanner,
    private val budget: BudgetService,
    authors: AuthorDirectory,
    private val requests: FeedRequests,
    private val computeDispatcher: CoroutineDispatcher,
    defaultAccount: DefaultAccountPreference = DefaultAccountPreference.None,
) : ViewModel() {
    /** [month] counts once [monthChosen]; until then the table follows the current month. */
    private data class Choice(
        val monthChosen: Boolean = false,
        val month: YearMonth? = null,
        /** The month to come back to from «Всё время». */
        val last: YearMonth? = null,
        val view: TableView = TableView.All,
        val categoryId: CategoryId? = null,
        val kind: OperationKind? = null,
        val tagId: TagId? = null,
        val query: String = "",
        val sort: TableSort = TableSort(),
    ) {
        fun filter(accountId: AccountId?, today: LocalDate) = TableFilter(
            month = if (monthChosen) month else today.yearMonth,
            view = view,
            accountId = accountId,
            categoryId = categoryId,
            kind = kind,
            tagId = tagId,
            query = query,
        )
    }

    private class Lists(
        val accounts: List<Account>,
        val categories: List<Category>,
        val payees: List<Payee>,
        val tags: List<Tag>,
        val mainCurrency: CurrencyCode?,
        val rates: FeedRates? = null,
    )

    private class Goals(val accounts: Set<AccountId>, val operations: Set<OperationId>)

    private class Inputs(val operations: List<Operation>, val refs: TableRefs, val uncategorized: Set<OperationId>?, val view: PlannedView, val goals: Goals)

    private val choice = MutableStateFlow(Choice())

    /** The text of the search field: typed on the main thread, so it never lags behind the keys. */
    var query: String by mutableStateOf("")
        private set

    private val planned = planner.observeFeed().shared(null).filterNotNull()

    private val lists: Flow<Lists> = combine(
        accounts.observeAccounts(includeArchived = true).distinctUntilChanged(),
        categories.observeCategories(includeArchived = true).distinctUntilChanged(),
        payees.observePayees().distinctUntilChanged(),
        tags.observeTags(includeArchived = true).distinctUntilChanged(),
        settings.observeBudgetSettings().map { it.mainCurrency }.distinctUntilChanged(),
    ) { accountList, categoryList, payeeList, tagList, mainCurrency -> Lists(accountList, categoryList, payeeList, tagList, mainCurrency) }
        .flatMapLatest(::withRates)

    private val refs: Flow<TableRefs> = combine(
        lists,
        authors.observeNames().distinctUntilChanged(),
        planned.map { it.today }.distinctUntilChanged(),
        planned.map { view -> view.rules.filter { it.isOneTime }.mapTo(mutableSetOf()) { it.id } }.distinctUntilChanged(),
    ) { lists, names, today, oneTimeRules ->
        TableRefs(lists.accounts, lists.categories, lists.payees, lists.tags, lists.mainCurrency, lists.rates, names, today, oneTimeRules)
    }

    /** The table does not wait for the budget: the marks and the counter follow. */
    private val uncategorized: Flow<Set<OperationId>?> = budget.observeUncategorized()
        .map { lines -> lines.mapTo(mutableSetOf()) { it.operationId } as Set<OperationId>? }
        .catch { emit(emptySet()) }
        .onStart { emit(null) }
        .distinctUntilChanged()

    private val goalState: Flow<Goals> = combine(goals.observeGoals(), goals.observeMoves()) { goalList, moves ->
        Goals(
            accounts = goalList.filter { it.closedAt == null }.mapTo(mutableSetOf()) { it.accountId },
            operations = moves.mapNotNullTo(mutableSetOf()) { it.operationId },
        )
    }

    val base: StateFlow<TableBase?> = flow {
        var previous: TableBase? = null
        val inputs = combine(operations.observeOperations(), refs, uncategorized, planned, goalState, ::Inputs).conflate()
        emitAll(inputs.map { input -> build(input, previous).also { previous = it } })
    }.flowOn(computeDispatcher).shared(null)

    val state: StateFlow<TableUiState> = combine(base.filterNotNull(), choice, requests.account, ::Triple)
        .conflate()
        .map { (base, choice, account) -> content(base, choice, account) }
        .flowOn(computeDispatcher)
        .shared(TableUiState.Loading)

    /** What the shown operations come to. Apart from [state], and only while the card shows it: a table edit does not wait for it. */
    val summary: StateFlow<MonthSummary?> = state
        .mapNotNull { it as? TableUiState.Content }
        .conflate()
        .map { shown -> MonthSummary.of(shown.rows.mapNotNull { it.operation }, shown.base.refs, SUMMARY_LINES) }
        .flowOn(computeDispatcher)
        .shared(null)

    private val markedKeys = MutableStateFlow(emptySet<String>())

    /**
     * The keys of the marked rows, kept here while the table leaves the screen. Some of them may not be shown: whatever
     * acts takes those that are.
     */
    val marks: Set<String> get() = markedKeys.value

    fun setMarks(keys: Set<String>) {
        markedKeys.value = keys
    }

    /** The entry line, kept while it is closed and while the table is off the screen: what is typed is not lost. */
    var line: LineDraft? by mutableStateOf(null)

    var lineShown: Boolean by mutableStateOf(false)
        private set

    private val preferredAccount = defaultAccount.observe().catch { emit(null) }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** With what was typed before, or a new one; `false` — the table is still loading. */
    fun showLine(): Boolean {
        val base = base.value ?: return false
        if (line == null || !lineShown && line?.hasText != true) {
            line = LineOptions.start(base.refs, base.allOperations, requests.account.value, preferredAccount.value)
        }
        lineShown = true
        return true
    }

    fun hideLine() {
        lineShown = false
    }

    /** What the marked rows come to; counted apart, so the marking does not wait for it. */
    val selection: StateFlow<SelectionSummary?> = combine(state, markedKeys, ::Pair)
        .conflate()
        .map { (state, keys) ->
            val content = state as? TableUiState.Content
            if (content == null || keys.isEmpty()) {
                null
            } else {
                SelectionSummary.of(content.rows.filter { it.key in keys }, content.base.refs).takeIf { it.count > 0 }
            }
        }
        .flowOn(computeDispatcher)
        .shared(null)

    /** «Открыть таблицей» of an envelope: all the operations of the category in the month, whatever narrowed the table. */
    fun showCategory(id: CategoryId, month: YearMonth) {
        query = ""
        requests.selectAccount(null)
        choice.update { Choice(monthChosen = true, month = month, last = month, categoryId = id, sort = it.sort) }
    }

    /** What is left in the envelopes of [month]; empty before the start of the budget and until it is counted. */
    fun envelopes(month: YearMonth): Flow<Map<CategoryId, Envelope>> = budget.observeMonth(month)
        .map { snapshot ->
            val active = (snapshot as? BudgetSnapshot.Ready)?.month as? BudgetMonth.Active
            active?.envelopes?.associateBy { it.categoryId }.orEmpty()
        }
        .catch { emit(emptyMap()) }

    suspend fun exists(id: OperationId): Boolean = operations.observeOperation(id).first() != null

    /** `null` — all time. The month is what the user wants to see now, so what looks through all time goes. */
    fun setMonth(month: YearMonth?) {
        query = ""
        choice.update { it.copy(monthChosen = true, month = month, last = month ?: shownMonth(it), view = TableView.All, query = "") }
    }

    fun step(delta: Int) {
        val base = base.value ?: return
        choice.update { chosen ->
            val shown = chosen.filter(null, base.refs.today)
            val next = shown.step(delta, chosen.last ?: base.refs.today.yearMonth, base.months)
            if (next == shown) chosen else chosen.copy(monthChosen = true, month = next.month, last = next.month)
        }
    }

    /** The second click takes the view off. */
    fun setView(view: TableView) = choice.update { it.copy(view = if (it.view == view) TableView.All else view) }

    fun showUncategorized() = choice.update { it.copy(view = TableView.Uncategorized) }

    fun setAccount(id: AccountId?) = requests.selectAccount(id)

    fun setCategory(id: CategoryId?) = choice.update { it.copy(categoryId = id) }

    fun setKind(kind: OperationKind?) = choice.update { it.copy(kind = kind) }

    fun setTag(id: TagId?) = choice.update { it.copy(tagId = id) }

    fun type(text: String) {
        query = text
        choice.update { it.copy(query = text) }
    }

    fun setSort(sort: TableSort) = choice.update { it.copy(sort = sort) }

    /** The month stays. */
    fun reset() {
        query = ""
        requests.selectAccount(null)
        choice.update { it.copy(view = TableView.All, categoryId = null, kind = null, tagId = null, query = "") }
    }

    private fun shownMonth(choice: Choice): YearMonth? = if (choice.monthChosen) choice.month ?: choice.last else choice.last

    private fun build(input: Inputs, previous: TableBase?): TableBase {
        val sortedOut = input.operations.mapNotNullTo(mutableSetOf()) { operation ->
            operation.id.takeIf { it in input.uncategorized.orEmpty() && operation.details.categoryId() == null }
        }
        val samePlan = previous != null && previous.refs === input.refs && previous.expected == input.view.expected
        return TableBase(
            operations = TableRowMapper.map(input.operations, input.refs, sortedOut, previous?.operations),
            planned = if (samePlan) previous.planned else TableRowMapper.planned(input.view.expected, input.refs),
            expected = input.view.expected,
            uncategorizedIds = sortedOut,
            goalAccounts = input.goals.accounts,
            goalOperations = input.goals.operations,
            uncategorizedKnown = input.uncategorized != null,
        )
    }

    private fun content(base: TableBase, choice: Choice, accountId: AccountId?): TableUiState.Content {
        val refs = base.refs
        val filter = choice.filter(accountId, refs.today)
        val matcher = TableMatcher(filter, refs.categories, refs.names, base.uncategorizedIds, refs.today)
        val rows = choice.sort.sorted(base.planned.filter(matcher::accepts) + base.operations.rows.filter(matcher::accepts))
        val sortOut = TableMatcher(filter.copy(view = TableView.Uncategorized), refs.categories, refs.names, base.uncategorizedIds, refs.today)
        val toSortOut = base.operations.rows.count(sortOut::accepts)
        return TableUiState.Content(base, filter, choice.sort, rows, TableTotals.of(rows, refs), matcher.search, toSortOut)
    }

    /** Again whenever the latest rate of a currency involved changes, with a table loaded for that moment. */
    private fun withRates(lists: Lists): Flow<Lists> {
        val main = lists.mainCurrency ?: return flowOf(lists)
        val foreign = lists.accounts.map { it.currency }.toSet() - main
        if (foreign.isEmpty()) return flowOf(lists)
        val currencies = foreign + main
        val changes = (currencies - RatesCalendar.AMD).map { exchangeRates.observeRateOnOrBefore(it, RatesCalendar.AMD, LATEST_RATE) }
        return combine(changes) { it.toList() }.distinctUntilChanged().mapLatest {
            val table = rateConverter.table(currencies, RatesCalendar.today(clock))
            Lists(lists.accounts, lists.categories, lists.payees, lists.tags, lists.mainCurrency, table::convert)
        }
    }

    private fun <T> Flow<T>.shared(initial: T): StateFlow<T> =
        stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), initial)

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L

        /** As many as the largest window shows. */
        const val SUMMARY_LINES = 14
        val LATEST_RATE = LocalDate(2100, 1, 1)
    }
}
