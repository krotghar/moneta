package app.moneta.feature.debts.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.model.account.Account
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.debt.DebtLedger
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.rates.Conversion
import app.moneta.core.rates.RateConverter
import app.moneta.core.rates.RatesCalendar
import app.moneta.feature.debts.logic.DebtsContent
import app.moneta.feature.debts.logic.DebtsMapper
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.LocalDate

sealed interface DebtsUiState {
    data object Loading : DebtsUiState

    /** [hasDebts] is false until the first debt operation: the screen then shows the empty state. */
    data class Content(
        val content: DebtsContent,
        val mainCurrency: CurrencyCode,
        val hasDebts: Boolean,
    ) : DebtsUiState
}

/** The list of people with debts: who owes the user, whom the user owes, who is settled. */
@OptIn(ExperimentalCoroutinesApi::class)
class DebtsViewModel(
    operations: OperationRepository,
    payees: PayeeRepository,
    accounts: AccountRepository,
    settings: SettingsRepository,
    today: TodaySource,
    private val rateConverter: RateConverter,
) : ViewModel() {

    private data class Input(
        val operations: List<Operation>,
        val payees: List<Payee>,
        val accounts: List<Account>,
        val main: CurrencyCode?,
        val day: LocalDate,
    )

    val state: StateFlow<DebtsUiState> = combine(
        operations.observeOperations(OperationFilter(kind = OperationKind.DEBT)),
        payees.observePayees(),
        accounts.observeAccounts(includeArchived = true),
        settings.observeBudgetSettings(),
        today.observeToday(),
    ) { operationList, payeeList, accountList, budgetSettings, day ->
        Input(operationList, payeeList, accountList, budgetSettings.mainCurrency, day)
    }.mapLatest { input ->
        val main = input.main ?: RatesCalendar.AMD
        val currencies = input.accounts.associate { it.id to it.currency }
        val people = DebtLedger.people(input.operations, currencies, input.payees, input.day)
        val rates = rateConverter.table(currencies.values.toSet() + main, input.day)
        val content = DebtsMapper.content(
            people, input.operations, currencies, main,
            toMain = { money -> if (money.currency == main) money else (rates.convert(money, main, input.day) as? Conversion.Converted)?.result },
            today = input.day,
        )
        DebtsUiState.Content(content, main, hasDebts = people.isNotEmpty()) as DebtsUiState
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), DebtsUiState.Loading)
}

private const val STOP_TIMEOUT_MILLIS = 5_000L
