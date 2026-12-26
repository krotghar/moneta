package app.moneta.feature.accounts.card

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.OperationRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

internal data class BalancePoint(val date: LocalDate, val minor: Long)

/** [points] are oldest first, the last one is today; fewer than two — there is nothing to draw. */
internal data class BalanceHistory(val currency: CurrencyCode, val points: List<BalancePoint>)

private data class HistoryInput(val account: Account?, val operations: List<Operation>, val today: LocalDate)

/** The balance of one account every two weeks of the last half a year, by the same query as the balance of the card. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class AccountBalanceViewModel(
    private val accountId: AccountId,
    private val accounts: AccountRepository,
    operations: OperationRepository,
    today: TodaySource,
) : ViewModel() {
    val state: StateFlow<BalanceHistory?> = combine(
        accounts.observeAccount(accountId),
        operations.observeOperations(OperationFilter(accountId = accountId)),
        today.observeToday(),
        ::HistoryInput,
    )
        .distinctUntilChanged()
        // A burst of writes counts once.
        .mapLatest {
            delay(SETTLE_MILLIS)
            history(it)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    private suspend fun history(input: HistoryInput): BalanceHistory? {
        val account = input.account ?: return null
        // Before the account was opened and before its first operation there is no history to show.
        val first = input.operations.minOfOrNull { it.date }
        val origin = if (first != null && first < account.startDate) first else account.startDate
        val dates = (POINTS - 1 downTo 0).map { input.today.minus(it * STEP_DAYS, DateTimeUnit.DAY) }.filter { it >= origin }
        val points = dates.map { date ->
            val balance = accounts.observeBalances(asOf = date).first().firstOrNull { it.accountId == accountId }
            BalancePoint(date, (balance?.balance ?: account.startBalance).amountMinor)
        }
        return BalanceHistory(account.currency, points)
    }

    private companion object {
        const val POINTS = 13
        const val STEP_DAYS = 14
        const val SETTLE_MILLIS = 300L
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
