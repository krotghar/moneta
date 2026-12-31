package app.moneta.feature.operations.feed

import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.operation.accountIds
import app.moneta.core.model.recurring.isOneTime
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.mapping.PlannedLookup
import app.moneta.core.designsystem.mapping.PlannedOccurrenceUi
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.designsystem.mapping.PlannedSheetUi
import app.moneta.core.model.recurring.PlannedView
import app.moneta.core.model.recurring.RecurringPlan
import app.moneta.core.model.recurring.RecurringPlanner
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.tag.Tag
import app.moneta.core.model.tag.TagId
import app.moneta.core.budget.BudgetService
import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.model.money.Money
import app.moneta.core.rates.RateConverter
import app.moneta.core.rates.RatesCalendar
import app.moneta.feature.operations.deletion.OperationDeletion
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.time.Clock

internal data class FoundLine(val title: String, val amounts: String?)

internal data class FeedChips(val month: String, val account: String, val category: String, val tag: String)

internal sealed interface FeedUiState {
    data object Loading : FeedUiState

    data class Content(
        val filter: FeedFilter,
        val chips: FeedChips,
        val menus: FeedMenus,
        /** The whole list in the order it is drawn, planned days above «Сегодня» included. */
        val timeline: FeedTimeline,
        val isEmpty: Boolean,
        val emptyTitle: String,
        /** «Найдено N» and «−X ֏ · +Y ֏» while a filter or the search is on; `null` otherwise. */
        val found: FoundLine? = null,
        /** All time shows the operations page by page; `true` while older days are left to load. */
        val hasMore: Boolean = false,
        /**
         * The card of every expected occurrence, whatever the filter and the search: the right column of a wide window
         * keeps showing an occurrence that the filter hides from the list.
         */
        val occurrences: Map<OccurrenceKey, PlannedSheetUi> = emptyMap(),
    ) : FeedUiState
}

/** What the screen shows once: a skipped occurrence with «Вернуть», or a message. */
internal sealed interface FeedEvent {
    data class Skipped(val key: OccurrenceKey) : FeedEvent
    data class Message(val text: String) : FeedEvent
}

/** Operations feed, all time or one month, with account, category and tag filters. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class OperationsFeedViewModel(
    private val operations: OperationRepository,
    accounts: AccountRepository,
    categories: CategoryRepository,
    payees: PayeeRepository,
    tags: TagRepository,
    settings: SettingsRepository,
    private val exchangeRates: ExchangeRateRepository,
    private val rateConverter: RateConverter,
    private val clock: Clock,
    planner: RecurringPlanner,
    private val deletion: OperationDeletion,
    private val recurring: RecurringOperationRepository,
    budget: BudgetService,
    val requests: FeedRequests = FeedRequests(),
) : ViewModel() {
    /** The filter and the page limit change together: a new filter starts from the first page. */
    private data class Query(val filter: FeedFilter, val limit: Int)

    private val query = MutableStateFlow(Query(FeedFilter(), PAGE_SIZE))

    private val reference = combine(
        accounts.observeAccounts(includeArchived = true),
        categories.observeCategories(includeArchived = true),
        payees.observePayees(),
        tags.observeTags(includeArchived = true),
        settings.observeBudgetSettings(),
    ) { accountList, categoryList, payeeList, tagList, budgetSettings ->
        Reference(accountList, categoryList, payeeList, tagList, budgetSettings.mainCurrency)
    }.flatMapLatest { ref -> withRates(ref) }

    private val overspent = budget.observeOverspent()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyMap())

    val state: StateFlow<FeedUiState> = query.map { it.filter }.distinctUntilChanged().flatMapLatest { current ->
        combine(
            observeFilteredAndAll(current.toOperationFilter()),
            reference,
            planner.observeFeed(),
            query,
            overspent,
        ) { (filtered, allOperations), ref, view, latest, below ->
            // Until flatMapLatest switches, the previous filter may still see the reset limit of the next one.
            if (latest.filter != current) null else content(current, filtered, allOperations, ref, view, latest.limit, below)
        }.filterNotNull()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), FeedUiState.Loading)

    private val eventChannel = Channel<FeedEvent>(Channel.BUFFERED)

    /** Skipped occurrences and failures, for the snackbar of the screen. */
    val events: Flow<FeedEvent> = eventChannel.receiveAsFlow()

    init {
        viewModelScope.launch { requests.account.collect(::applyAccount) }
    }

    fun delete(id: OperationId) = deletion.delete(id)

    /** «Пропустить»: the occurrence leaves the feed; the screen offers «Вернуть». */
    fun skip(key: OccurrenceKey) {
        viewModelScope.launch {
            try {
                recurring.skip(key.recurringOperationId, key.date)
                eventChannel.send(FeedEvent.Skipped(key))
            } catch (_: DomainException.Conflict) {
                eventChannel.send(FeedEvent.Message("Уже проведена"))
            } catch (_: DomainException) {
                eventChannel.send(FeedEvent.Message("Не удалось пропустить"))
            }
        }
    }

    /** «Вернуть» after a skip. */
    fun unskip(key: OccurrenceKey) {
        viewModelScope.launch {
            try {
                recurring.unskip(key.recurringOperationId, key.date)
            } catch (_: DomainException) {
                eventChannel.send(FeedEvent.Message("Не удалось вернуть"))
            }
        }
    }

    /** `null` — all time. */
    fun setMonth(month: YearMonth?) = setFilter { it.copy(month = month) }

    fun setAccount(accountId: AccountId?) {
        requests.selectAccount(accountId)
        applyAccount(accountId)
    }

    private fun applyAccount(accountId: AccountId?) {
        if (query.value.filter.accountId != accountId) setFilter { it.copy(accountId = accountId) }
    }

    fun setCategory(categoryId: CategoryId?) = setFilter { it.copy(categoryId = categoryId) }

    fun setTag(tagId: TagId?) = setFilter { it.copy(tagId = tagId) }

    /** The search text; the screen sends it after a short pause in typing. */
    fun setQuery(text: String) = setFilter { it.copy(query = text) }

    /** «Сбросить»: the chip filters go, the search stays. */
    fun resetChips() {
        requests.selectAccount(null)
        setFilter { FeedFilter(query = it.query) }
    }

    /** «Сбросить фильтры» of an empty result: everything goes. */
    fun resetAll() {
        requests.selectAccount(null)
        setFilter { FeedFilter() }
    }

    /** Shows the next page of older days; the screen calls it when the end of the list comes into view. */
    fun loadMore() = query.update { it.copy(limit = it.limit + PAGE_SIZE) }

    private fun setFilter(change: (FeedFilter) -> FeedFilter) = query.update { Query(change(it.filter), PAGE_SIZE) }

    /** Without account, tag and dates the filtered list is the whole table: one query serves both. */
    private fun observeFilteredAndAll(filter: OperationFilter): Flow<Pair<List<Operation>, List<Operation>>> {
        val all = operations.observeOperations()
        return if (filter == OperationFilter()) all.map { it to it } else combine(operations.observeOperations(filter), all) { f, a -> f to a }
    }

    private class Reference(
        val accounts: List<Account>,
        val categories: List<Category>,
        val payees: List<Payee>,
        val tags: List<Tag>,
        val mainCurrency: CurrencyCode?,
        val rates: FeedRates? = null,
    )

    /**
     * Emits again whenever the latest rate of a currency involved changes, with a table loaded for that moment.
     * The table holds the foreign account currencies and the main one: a conversion goes through AMD.
     */
    private fun withRates(ref: Reference): Flow<Reference> {
        val main = ref.mainCurrency ?: return flowOf(ref)
        val foreign = ref.accounts.map { it.currency }.toSet() - main
        if (foreign.isEmpty()) return flowOf(ref)
        val currencies = foreign + main
        val changes = (currencies - RatesCalendar.AMD).map { exchangeRates.observeRateOnOrBefore(it, RatesCalendar.AMD, LATEST_RATE) }
        return combine(changes) { }.mapLatest {
            val table = rateConverter.table(currencies, RatesCalendar.today(clock))
            Reference(ref.accounts, ref.categories, ref.payees, ref.tags, ref.mainCurrency, table::convert)
        }
    }

    private suspend fun content(
        current: FeedFilter,
        filtered: List<Operation>,
        allOperations: List<Operation>,
        ref: Reference,
        view: PlannedView,
        shownLimit: Int,
        overspent: Map<YearMonth, Map<CategoryId, Money>>,
    ): FeedUiState.Content {
        val today = view.today
        val categoryIds = current.categoryIds(ref.categories)
        val search = FeedSearch.of(current.query)
        val names = FeedSearch.Names.of(ref.accounts, ref.categories, ref.payees, ref.tags)
        val (future, matching) = filtered
            .filter { current.accepts(it, categoryIds) && search.matches(it, names) }
            .partition { it.date > today }
        val shown = if (current.month == null) firstDays(matching, shownLimit) else matching
        val oneTimeRules = view.rules.filter { it.isOneTime }.mapTo(mutableSetOf()) { it.id }
        val sums = FeedSums(ref.mainCurrency, ref.rates)
        val days = FeedMapper.map(
            operations = shown,
            accounts = ref.accounts,
            categories = ref.categories,
            payees = ref.payees,
            tags = ref.tags,
            mainCurrency = ref.mainCurrency,
            rates = ref.rates,
            today = today,
            oneTimeRules = oneTimeRules,
            alerts = EnvelopeAlerts.of(allOperations, names.accounts, overspent, today),
        )
        val lookup = PlannedLookup.of(ref.accounts, ref.categories, ref.payees)
        // Every occurrence, whatever the filter: the card open in the right column does not close on a search.
        val occurrences = view.expected
            .mapNotNull { occurrence -> PlannedOccurrenceUi.sheet(occurrence, today, lookup)?.let { occurrence.key to it } }
            .toMap()
        // The search looks for what happened: nothing planned is shown while it is on.
        val recurringItems = view.expected
            .filter { search.isEmpty && current.accepts(it, categoryIds, today) }
            .mapNotNull { occurrence ->
                val row = PlannedOccurrenceUi.row(occurrence, today, lookup) ?: return@mapNotNull null
                val sheet = occurrences[occurrence.key] ?: return@mapNotNull null
                FeedItem.Recurring(row, sheet)
            }
        val awaitingSpending = recurringItems
            .filter { it.row.actionable && it.row.amountKind == AmountKind.Expense }
            .map { MoneyFlow(it.row.amount, it.row.date, income = false) }
        val timeline = FeedTimelineBuilder.build(
            days = days,
            future = if (search.isEmpty) {
                FeedMapper.planned(future, ref.accounts, ref.categories, ref.payees, ref.tags, today, oneTimeRules)
            } else {
                emptyList()
            },
            recurring = recurringItems,
            today = today,
            horizon = RecurringPlan.feedHorizon(today),
            awaitingTotal = sums.total(awaitingSpending)?.let { sums.text(it, AmountSign.Minus) },
        )
        val menus = FeedMenus.build(
            earliestOperation = allOperations.minOfOrNull { it.date },
            today = today,
            accounts = ref.accounts,
            accountIdsWithOperations = allOperations.flatMap { it.details.accountIds() }.toSet(),
            categories = ref.categories,
            tags = ref.tags,
        )
        val monthLabel = current.month?.let { RuDates.monthName(it, today.year) }
        return FeedUiState.Content(
            filter = current,
            chips = FeedChips(
                month = monthLabel ?: ALL_TIME,
                account = menus.accounts.firstOrNull { it.value == current.accountId }?.label ?: ALL_ACCOUNTS,
                category = menus.categories.firstOrNull { it.value == current.categoryId }?.label ?: CATEGORY,
                tag = menus.tags.firstOrNull { it.value == current.tagId }?.label ?: TAGS,
            ),
            menus = menus,
            timeline = timeline,
            isEmpty = timeline.items.isEmpty(),
            emptyTitle = when {
                !search.isEmpty -> "Ничего не нашлось"
                monthLabel != null -> "Операций за ${monthLabel.replaceFirstChar { it.lowercase() }} нет"
                current.accountId != null || current.categoryId != null || current.tagId != null -> "Операций по этим фильтрам нет"
                else -> "Операций пока нет"
            },
            hasMore = shown.size < matching.size,
            found = if (current.isActive) FoundLine("Найдено ${matching.size}", sums.filterTotal(matching, names.accounts)) else null,
            occurrences = occurrences,
        )
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
        val LATEST_RATE = LocalDate(2100, 1, 1)
        const val PAGE_SIZE = 100
        const val ALL_TIME = "Всё время"
        const val ALL_ACCOUNTS = "Все счета"
        const val CATEGORY = "Категория"
        const val TAGS = "Метки"
    }
}
