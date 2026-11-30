package app.moneytracker.feature.currency.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.rate.ExchangeRate
import app.moneytracker.core.model.repository.ExchangeRateRepository
import app.moneytracker.core.rates.ManualRates
import app.moneytracker.core.rates.RatesCalendar
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock

enum class ManualRateError { NOT_A_NUMBER, NOT_POSITIVE, FUTURE_DATE, SAVE_FAILED }

/** [rates] newest first; [editError] is the validation result of the last manual edit. */
data class CurrencyHistoryState(
    val currency: CurrencyCode,
    val rates: List<ExchangeRate>,
    val editError: ManualRateError?,
)

/** Rate history of one currency to AMD for the last year, with manual edit and reset. */
@OptIn(ExperimentalCoroutinesApi::class)
class CurrencyHistoryViewModel(
    private val currency: CurrencyCode,
    repository: ExchangeRateRepository,
    private val manualRates: ManualRates,
    private val clock: Clock,
) : ViewModel() {
    private val today = MutableStateFlow(RatesCalendar.today(clock))
    private val editError = MutableStateFlow<ManualRateError?>(null)

    val state: StateFlow<CurrencyHistoryState> = combine(
        today.flatMapLatest { day ->
            repository.observeRates(currency, RatesCalendar.AMD, day.minus(HISTORY_PERIOD), day).map { it.reversed() }
        },
        editError,
    ) { rates, error -> CurrencyHistoryState(currency, rates, error) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CurrencyHistoryState(currency, emptyList(), null))

    /** [input] is AMD for one unit, `.` or `,` as the decimal separator. */
    fun setManualRate(date: LocalDate, input: String) {
        val rate = try {
            FixedDecimal.parse(input.trim().replace(',', '.'))
        } catch (_: NumberFormatException) {
            null
        } catch (_: ArithmeticException) {
            null
        }
        today.value = RatesCalendar.today(clock)
        val error = when {
            rate == null -> ManualRateError.NOT_A_NUMBER
            rate.scaled <= 0 -> ManualRateError.NOT_POSITIVE
            date > today.value -> ManualRateError.FUTURE_DATE
            else -> null
        }
        editError.value = error
        if (error == null && rate != null) {
            save { manualRates.set(currency, date, rate) }
        }
    }

    fun clearManualRate(date: LocalDate) {
        save { manualRates.clear(currency, date) }
    }

    private fun save(action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                editError.value = ManualRateError.SAVE_FAILED
            }
        }
    }

    private companion object {
        val HISTORY_PERIOD = DatePeriod(years = 1)
    }
}
