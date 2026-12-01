package app.moneytracker.feature.operations.feed

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneytracker.core.designsystem.format.AmountSign
import app.moneytracker.core.designsystem.format.RuDates
import app.moneytracker.core.designsystem.format.formatAmount
import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationDetails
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
    ) : FeedUiState
}

/** Operations feed of one month with account, category and tag filters. */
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
) : ViewModel() {
    private val filter = MutableStateFlow(RatesCalendar.today(clock).let { FeedFilter(YearMonth(it.year, it.month)) })

    private val reference = combine(
        accounts.observeAccounts(includeArchived = true),
        categories.observeCategories(includeArchived = true),
        payees.observePayees(),
        tags.observeTags(includeArchived = true),
        settings.observeBudgetSettings(),
    ) { accountList, categoryList, payeeList, tagList, budgetSettings ->
        Reference(accountList, categoryList, payeeList, tagList, budgetSettings.mainCurrency)
    }.flatMapLatest { ref -> withRates(ref) }

    val state: StateFlow<FeedUiState> = filter.flatMapLatest { current ->
        combine(
            operations.observeOperations(current.toOperationFilter()),
            operations.observeOperations(),
            reference,
            planned.observe(),
        ) { monthOperations, allOperations, ref, plannedList ->
            content(current, monthOperations, allOperations, ref, plannedList)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), FeedUiState.Loading)

    fun setMonth(month: YearMonth) = filter.update { it.copy(month = month) }

    fun setAccount(accountId: AccountId?) = filter.update { it.copy(accountId = accountId) }

    fun setCategory(categoryId: CategoryId?) = filter.update { it.copy(categoryId = categoryId) }

    fun setTag(tagId: TagId?) = filter.update { it.copy(tagId = tagId) }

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
        monthOperations: List<Operation>,
        allOperations: List<Operation>,
        ref: Reference,
        plannedList: List<PlannedOperation>,
    ): FeedUiState.Content {
        val today = RatesCalendar.today(clock)
        val categoryIds = current.categoryIds(ref.categories)
        val shown = monthOperations.filter { current.accepts(it, categoryIds) }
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
        val monthLabel = RuDates.monthName(current.month, today.year)
        return FeedUiState.Content(
            filter = current,
            chips = FeedChips(
                month = monthLabel,
                account = menus.accounts.firstOrNull { it.value == current.accountId }?.label ?: ALL_ACCOUNTS,
                category = menus.categories.firstOrNull { it.value == current.categoryId }?.label ?: CATEGORY,
                tag = menus.tags.firstOrNull { it.value == current.tagId }?.label ?: TAGS,
            ),
            menus = menus,
            planned = plannedBlock(plannedList),
            days = days,
            isEmpty = days.isEmpty(),
            emptyTitle = "Операций за ${monthLabel.replaceFirstChar { it.lowercase() }} нет",
        )
    }

    private fun plannedBlock(items: List<PlannedOperation>): PlannedBlock? {
        if (items.isEmpty()) return null
        val currencies = items.map { it.amount.currency }.toSet()
        val total = currencies.singleOrNull()?.let { currency ->
            val sum = items.sumOf { if (it.income) it.amount.amountMinor else -it.amount.amountMinor }
            formatAmount(Money(sum, currency), AmountSign.Auto)
        }
        return PlannedBlock("Запланировано на сегодня · ${items.size}", total, items)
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
        const val ALL_ACCOUNTS = "Все счета"
        const val CATEGORY = "Категория"
        const val TAGS = "Метки"
    }
}
