package app.moneta.feature.accounts.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountBalance
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.goal.GoalLedger
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.feature.accounts.goals.GoalTexts
import app.moneta.feature.accounts.logic.GoalStripUi
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.debt.DebtLedger
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.rates.RateConverter
import app.moneta.core.rates.RatesCalendar
import app.moneta.feature.accounts.logic.AccountsSummary
import app.moneta.feature.accounts.logic.AccountsSummaryBuilder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth

sealed interface AccountsUiState {
    data object Loading : AccountsUiState

    /** [mainCurrencyChosen] is false when the budget has no main currency yet: totals are then in AMD. */
    data class Content(
        val summary: AccountsSummary,
        val mainCurrency: CurrencyCode,
        val mainCurrencyChosen: Boolean,
    ) : AccountsUiState
}

/** Accounts screen: groups «В бюджете» / «Вне бюджета», totals in the main currency, hidden accounts. */
@OptIn(ExperimentalCoroutinesApi::class)
class AccountsViewModel(
    accounts: AccountRepository,
    settings: SettingsRepository,
    private val exchangeRates: ExchangeRateRepository,
    private val rateConverter: RateConverter,
    today: TodaySource,
    operations: OperationRepository,
    payees: PayeeRepository,
    budget: BudgetService? = null,
    goals: SavingsGoalRepository? = null,
) : ViewModel() {

    private data class Input(
        val accounts: List<Account>,
        val balances: List<AccountBalance>,
        val day: LocalDate,
        val mainCurrency: CurrencyCode?,
        val debtOperations: List<Operation>,
        val payees: List<Payee>,
        val budgetMonth: BudgetMonth.Active?,
        val goalStrips: Map<AccountId, GoalStripUi>,
    )

    /** The goals bar of each account with goals: its own operations are read only for those accounts. */
    private val goalStrips: Flow<Map<AccountId, GoalStripUi>> = if (goals == null) {
        flowOf(emptyMap())
    } else {
        combine(goals.observeGoals(), goals.observeMoves(), accounts.observeAccounts(includeArchived = true)) { goalList, moves, accountList ->
            Triple(goalList, moves, accountList.associate { it.id to it.currency })
        }.flatMapLatest { (goalList, moves, currencies) ->
            val ids = goalList.map { it.accountId }.distinct().filter { it in currencies }
            if (ids.isEmpty()) {
                flowOf(emptyMap())
            } else {
                combine(ids.map { id -> operations.observeOperations(OperationFilter(accountId = id)) }) { lists ->
                    ids.zip(lists.toList()).mapNotNull { (id, list) ->
                        val ledger = GoalLedger.of(id, 0, goalList, moves, list.associateBy { it.id }, LocalDate(1970, 1, 1), 1)
                        GoalTexts.strip(ledger.goals, currencies.getValue(id))?.let { id to it }
                    }.toMap()
                }
            }
        }.catch { emit(emptyMap()) }
    }

    val state: StateFlow<AccountsUiState> = combine(
        accounts.observeAccounts(includeArchived = true),
        today.observeToday().flatMapLatest { day -> accounts.observeBalances(asOf = day).map { day to it } },
        settings.observeBudgetSettings(),
        combine(operations.observeOperations(OperationFilter(kind = OperationKind.DEBT)), payees.observePayees()) { debts, people -> debts to people },
        combine(rateWrites(), currentBudgetMonth(budget, today), goalStrips) { _, month, strips -> month to strips },
    ) { accountList, (day, balanceList), budgetSettings, (debtList, payeeList), (budgetMonth, strips) ->
        Input(accountList, balanceList, day, budgetSettings.mainCurrency, debtList, payeeList, budgetMonth, strips)
    }
        .mapLatest { (accountList, balanceList, day, chosenMain, debtList, payeeList, budgetMonth, strips) ->
            val main = chosenMain ?: RatesCalendar.AMD
            val people = DebtLedger.people(debtList, accountList.associate { it.id to it.currency }, payeeList, day)
            val foreign = (accountList.filter { !it.archived || it.inBudget }.map { it.currency } + people.flatMap { person -> person.balances.map { it.currency } }).toSet() + main
            val rates = rateConverter.table(foreign, day)
            val balances = balanceList.associate { it.accountId to it.balance }
            AccountsUiState.Content(
                summary = AccountsSummaryBuilder.compute(accountList, balances, main, rates, day, people, budgetMonth, strips),
                mainCurrency = main,
                mainCurrencyChosen = chosenMain != null,
            ) as AccountsUiState
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), AccountsUiState.Loading)

    /**
     * The current calendar month of the budget, `null` while it is computed, while the budget is not started, when the
     * computation fails or there is no budget in the graph: the accounts never wait for the budget.
     */
    private fun currentBudgetMonth(budget: BudgetService?, today: TodaySource): Flow<BudgetMonth.Active?> {
        if (budget == null) return flowOf(null)
        return today.observeToday()
            .map { YearMonth(it.year, it.month) }
            .distinctUntilChanged()
            .flatMapLatest { month ->
                budget.observeMonth(month)
                    .map<BudgetSnapshot, BudgetMonth.Active?> { (it as? BudgetSnapshot.Ready)?.month as? BudgetMonth.Active }
                    .onStart { emit(null) }
                    .catch { emit(null) }
            }
    }

    /**
     * Fires on every write to the rates table (SQLDelight notifies per table), so totals are recounted when a
     * rate arrives. The watched row is a fixed, practically empty lookup: one cheap query, whatever the
     * currencies and balances are; `mapLatest` above merges a burst of writes into one recount.
     */
    private fun rateWrites(): Flow<Unit> =
        exchangeRates.observeRateOnOrBefore(WATCHED_CURRENCY, RatesCalendar.AMD, EARLIEST).map { }
}

private val WATCHED_CURRENCY = CurrencyCode("USD")
private val EARLIEST = LocalDate(1900, 1, 1)

private const val STOP_TIMEOUT_MILLIS = 5_000L
