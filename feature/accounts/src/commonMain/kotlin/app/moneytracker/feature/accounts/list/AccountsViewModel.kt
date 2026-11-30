package app.moneytracker.feature.accounts.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.core.model.repository.ExchangeRateRepository
import app.moneytracker.core.model.repository.SettingsRepository
import app.moneytracker.core.rates.RateConverter
import app.moneytracker.core.rates.RatesCalendar
import app.moneytracker.feature.accounts.logic.AccountsSummary
import app.moneytracker.feature.accounts.logic.AccountsSummaryBuilder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.datetime.LocalDate
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlin.time.Clock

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
    private val clock: Clock,
) : ViewModel() {

    val state: StateFlow<AccountsUiState> = combine(
        accounts.observeAccounts(includeArchived = true),
        accounts.observeBalances(),
        settings.observeBudgetSettings(),
        rateWrites(),
    ) { accountList, balanceList, budgetSettings, _ -> Triple(accountList, balanceList, budgetSettings.mainCurrency) }
        .mapLatest { (accountList, balanceList, chosenMain) ->
            val main = chosenMain ?: RatesCalendar.AMD
            val today = RatesCalendar.today(clock)
            val foreign = accountList.filter { !it.archived }.map { it.currency }.toSet() + main
            val rates = rateConverter.table(foreign, today)
            val balances = balanceList.associate { it.accountId to it.balance }
            AccountsUiState.Content(
                summary = AccountsSummaryBuilder.compute(accountList, balances, main, rates, today),
                mainCurrency = main,
                mainCurrencyChosen = chosenMain != null,
            ) as AccountsUiState
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), AccountsUiState.Loading)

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
