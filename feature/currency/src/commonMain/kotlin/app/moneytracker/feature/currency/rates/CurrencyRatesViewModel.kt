package app.moneytracker.feature.currency.rates

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.rate.ExchangeRate
import app.moneytracker.core.model.repository.ExchangeRateRepository
import app.moneytracker.core.rates.RatesCalendar
import app.moneytracker.core.rates.RatesRefresher
import app.moneytracker.core.rates.RefreshResult
import app.moneytracker.core.rates.TrackedCurrencies
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlin.time.Clock

/** [rate] is the latest stored rate on or before today, `null` if none was ever loaded. */
data class CurrencyRateRow(val currency: CurrencyCode, val rate: ExchangeRate?)

sealed interface RefreshStatus {
    data object Idle : RefreshStatus
    data object InProgress : RefreshStatus
    data class Finished(val result: RefreshResult) : RefreshStatus
}

/** [today] is the Yerevan date the rows are shown for. */
data class CurrencyRatesState(
    val rows: List<CurrencyRateRow>,
    val refresh: RefreshStatus,
    val today: LocalDate,
)

/** The "Currencies and rates" list: tracked currencies with their current rate to AMD. */
@OptIn(ExperimentalCoroutinesApi::class)
class CurrencyRatesViewModel(
    tracked: TrackedCurrencies,
    repository: ExchangeRateRepository,
    private val refresher: RatesRefresher,
    private val clock: Clock,
) : ViewModel() {
    private val refreshStatus = MutableStateFlow<RefreshStatus>(RefreshStatus.Idle)

    /** Moved forward on refresh, so a screen kept open past midnight shows the new day's rate. */
    private val today = MutableStateFlow(RatesCalendar.today(clock))

    private val rows = combine(tracked.observe(), today, ::Pair).flatMapLatest { (currencies, day) ->
        val sorted = currencies.sortedBy { it.value }
        if (sorted.isEmpty()) {
            flowOf(emptyList())
        } else {
            combine(sorted.map { currency ->
                repository.observeRateOnOrBefore(currency, RatesCalendar.AMD, day).map { CurrencyRateRow(currency, it) }
            }) { it.toList() }
        }
    }

    val state: StateFlow<CurrencyRatesState> = combine(rows, refreshStatus, today, ::CurrencyRatesState)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            CurrencyRatesState(emptyList(), RefreshStatus.Idle, today.value),
        )

    fun refresh() {
        if (refreshStatus.value == RefreshStatus.InProgress) return
        refreshStatus.value = RefreshStatus.InProgress
        today.value = RatesCalendar.today(clock)
        viewModelScope.launch {
            val result = try {
                refresher.refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                RefreshResult.Failed(e)
            }
            refreshStatus.value = RefreshStatus.Finished(result)
        }
    }
}
