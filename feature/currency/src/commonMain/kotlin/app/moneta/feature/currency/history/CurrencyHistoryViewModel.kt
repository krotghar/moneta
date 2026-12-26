package app.moneta.feature.currency.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.rate.ExchangeRate
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.rates.ManualRates
import app.moneta.core.rates.RatesCalendar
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

/** Why a typed manual rate was not accepted; returned by [CurrencyHistoryViewModel.setManualRate]. */
enum class ManualRateError { NOT_A_NUMBER, NOT_POSITIVE, FUTURE_DATE }

/** Outcome of a write that finished after the sheet was closed. */
enum class HistoryNotice {
    SAVE_FAILED,
    CLEAR_FAILED,

    /** The manual rate is gone, but the bank could not be reached for the official one. */
    OFFICIAL_NOT_LOADED,
}

/** [rates] newest first; [notice] is shown once and dismissed; [today] is the Yerevan date. */
data class CurrencyHistoryState(
    val currency: CurrencyCode,
    val today: LocalDate,
    val rates: List<ExchangeRate>,
    val notice: HistoryNotice?,
)

private const val WORD_JOINER = '\u2060'

/** The typed number; `null` when it is not one. */
internal fun parseManualRate(input: String): FixedDecimal? = try {
    FixedDecimal.parse(input.filterNot { it.isWhitespace() || it == WORD_JOINER }.replace(',', '.'))
} catch (_: NumberFormatException) {
    null
} catch (_: ArithmeticException) {
    null
}

/** Rate history of one currency to AMD for the last year, with manual edit and reset. */
@OptIn(ExperimentalCoroutinesApi::class)
class CurrencyHistoryViewModel(
    private val currency: CurrencyCode,
    repository: ExchangeRateRepository,
    private val manualRates: ManualRates,
    private val clock: Clock,
) : ViewModel() {
    private val today = MutableStateFlow(RatesCalendar.today(clock))
    private val notice = MutableStateFlow<HistoryNotice?>(null)

    val state: StateFlow<CurrencyHistoryState> = combine(
        today.flatMapLatest { day ->
            repository.observeRates(currency, RatesCalendar.AMD, day.minus(HISTORY_PERIOD), day).map { it.reversed() }
        },
        notice,
        today,
    ) { rates, current, day -> CurrencyHistoryState(currency, day, rates, current) }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            CurrencyHistoryState(currency, today.value, emptyList(), null),
        )

    /**
     * [input] is AMD for one unit, `.` or `,` as the decimal separator, spaces between thousands allowed (a thin space with a word joiner, as in formatted amounts, too).
     * Returns the validation error, `null` when the rate was accepted and is being saved.
     */
    fun setManualRate(date: LocalDate, input: String): ManualRateError? {
        val rate = parseManualRate(input)
        today.value = RatesCalendar.today(clock)
        val error = when {
            rate == null -> ManualRateError.NOT_A_NUMBER
            rate.scaled <= 0 -> ManualRateError.NOT_POSITIVE
            date > today.value -> ManualRateError.FUTURE_DATE
            else -> null
        }
        if (error == null && rate != null) {
            write(HistoryNotice.SAVE_FAILED) {
                manualRates.set(currency, date, rate)
                null
            }
        }
        return error
    }

    fun dismissNotice() {
        notice.value = null
    }

    fun clearManualRate(date: LocalDate) {
        write(HistoryNotice.CLEAR_FAILED) {
            val reloaded = manualRates.clear(currency, date)
            if (reloaded != null && reloaded.failed.isNotEmpty()) HistoryNotice.OFFICIAL_NOT_LOADED else null
        }
    }

    private fun write(onError: HistoryNotice, action: suspend () -> HistoryNotice?) {
        viewModelScope.launch {
            val outcome = try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                onError
            }
            if (outcome != null) notice.value = outcome
        }
    }

    private companion object {
        val HISTORY_PERIOD = DatePeriod(years = 1)
    }
}
