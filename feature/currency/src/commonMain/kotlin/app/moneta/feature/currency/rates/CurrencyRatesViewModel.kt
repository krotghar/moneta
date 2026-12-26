package app.moneta.feature.currency.rates

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.rate.ExchangeRate
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.rates.RatesCalendar
import app.moneta.core.rates.RatesRefresher
import app.moneta.core.rates.RefreshResult
import app.moneta.core.rates.TrackedCurrencies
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

/** [today] is the Yerevan date the rows are shown for; [loaded] is `false` until the rows have been read. */
data class CurrencyRatesState(
    val rows: List<CurrencyRateRow>,
    val refresh: RefreshStatus,
    val today: LocalDate,
    val loaded: Boolean = true,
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

    val state: StateFlow<CurrencyRatesState> = combine(rows, refreshStatus, today) { rows, refresh, day -> CurrencyRatesState(rows, refresh, day) }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            CurrencyRatesState(emptyList(), RefreshStatus.Idle, today.value, loaded = false),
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
