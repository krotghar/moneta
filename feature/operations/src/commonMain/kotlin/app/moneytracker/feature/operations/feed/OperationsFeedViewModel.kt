package app.moneytracker.feature.operations.feed

import app.moneytracker.core.model.operation.OperationFilter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneytracker.core.designsystem.component.AmountKind
import app.moneytracker.core.designsystem.format.AmountSign
import app.moneytracker.core.designsystem.format.RuDates
import app.moneytracker.core.designsystem.format.formatAmount
import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.common.TodaySource
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.core.model.payee.Payee
import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.core.model.repository.CategoryRepository
import app.moneytracker.core.model.repository.ExchangeRateRepository
import app.moneytracker.core.model.repository.OperationRepository
import app.moneytracker.core.model.repository.PayeeRepository
import app.moneytracker.core.model.repository.SettingsRepository
import app.moneytracker.core.model.repository.TagRepository
import app.moneytracker.core.model.tag.Tag
import app.moneytracker.core.model.tag.TagId
import app.moneytracker.core.rates.RateConverter
import app.moneytracker.core.rates.RatesCalendar
import app.moneytracker.feature.operations.deletion.OperationDeletion
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

internal data class FeedChips(val month: String, val account: String, val category: String, val tag: String)

/** The «Запланировано» block: [total] is `null` when the planned amounts are in different currencies. */
internal data class PlannedBlock(val title: String, val total: String?, val rows: List<PlannedOperation>)

internal sealed interface FeedUiState {
    data object Loading : FeedUiState

    data class Content(
        val filter: FeedFilter,
        val chips: FeedChips,
        val menus: FeedMenus,
        val planned: PlannedBlock?,
        val days: List<FeedDay>,
        val isEmpty: Boolean,
        val emptyTitle: String,
        /** All time shows the operations page by page; `true` while older days are left to load. */
        val hasMore: Boolean = false,
    ) : FeedUiState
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
    planned: PlannedOperationsSource,
    today: TodaySource,
    private val deletion: OperationDeletion,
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

    val state: StateFlow<FeedUiState> = query.map { it.filter }.distinctUntilChanged().flatMapLatest { current ->
        combine(
            observeFilteredAndAll(current.toOperationFilter()),
            reference,
            combine(planned.observe(), today.observeToday()) { plannedList, day -> plannedList to day },
            query,
        ) { (filtered, allOperations), ref, (plannedList, day), latest ->
            // Until flatMapLatest switches, the previous filter may still see the reset limit of the next one.
            if (latest.filter != current) null else content(current, filtered, allOperations, ref, plannedList, day, latest.limit)
        }.filterNotNull()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), FeedUiState.Loading)

    fun delete(id: OperationId) = deletion.delete(id)

    /** `null` — all time. */
    fun setMonth(month: YearMonth?) = setFilter { it.copy(month = month) }

    fun setAccount(accountId: AccountId?) = setFilter { it.copy(accountId = accountId) }

    fun setCategory(categoryId: CategoryId?) = setFilter { it.copy(categoryId = categoryId) }

    fun setTag(tagId: TagId?) = setFilter { it.copy(tagId = tagId) }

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
        plannedList: List<PlannedOperation>,
        today: LocalDate,
        shownLimit: Int,
    ): FeedUiState.Content {
        val categoryIds = current.categoryIds(ref.categories)
        val (future, matching) = filtered.filter { current.accepts(it, categoryIds) }.partition { it.date > today }
        val shown = if (current.month == null) firstDays(matching, shownLimit) else matching
        val days = FeedMapper.map(
            operations = shown,
            accounts = ref.accounts,
            categories = ref.categories,
            payees = ref.payees,
            tags = ref.tags,
            mainCurrency = ref.mainCurrency,
            rates = ref.rates,
            today = today,
        )
        val menus = FeedMenus.build(
            earliestOperation = allOperations.minOfOrNull { it.date },
            today = today,
            accounts = ref.accounts,
            accountIdsWithOperations = allOperations.flatMap { it.accountIds() }.toSet(),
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
            planned = plannedBlock(
                plannedList,
                FeedMapper.planned(future, ref.accounts, ref.categories, ref.payees, ref.tags, today),
            ),
            days = days,
            isEmpty = days.isEmpty(),
            emptyTitle = when {
                monthLabel != null -> "Операций за ${monthLabel.replaceFirstChar { it.lowercase() }} нет"
                current.accountId != null || current.categoryId != null || current.tagId != null -> "Операций по этим фильтрам нет"
                else -> "Операций пока нет"
            },
            hasMore = shown.size < matching.size,
        )
    }

    /** Due recurring operations first, then the operations dated after today. Transfers do not change the total. */
    private fun plannedBlock(due: List<PlannedOperation>, future: List<PlannedOperation>): PlannedBlock? {
        val items = due + future
        if (items.isEmpty()) return null
        val currencies = items.filter { it.amountKind != AmountKind.Transfer }.map { it.amount.currency }.toSet()
        val total = currencies.singleOrNull()?.let { currency ->
            val sum = items.sumOf {
                when (it.amountKind) {
                    AmountKind.Income, AmountKind.PlannedIncome -> it.amount.amountMinor
                    AmountKind.Transfer, AmountKind.Balance -> 0
                    AmountKind.Expense, AmountKind.PlannedExpense -> -it.amount.amountMinor
                }
            }
            formatAmount(Money(sum, currency), AmountSign.Auto)
        }
        val title = if (future.isEmpty()) "Запланировано на сегодня · ${items.size}" else "Запланировано · ${items.size}"
        return PlannedBlock(title, total, items)
    }

    private fun Operation.accountIds(): List<AccountId> = when (val d = details) {
        is OperationDetails.Expense -> listOf(d.accountId)
        is OperationDetails.Income -> listOf(d.accountId)
        is OperationDetails.Transfer -> listOf(d.fromAccountId, d.toAccountId)
        is OperationDetails.Debt -> listOf(d.accountId)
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
