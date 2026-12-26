package app.moneta.feature.currency.wide

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.designsystem.component.formatShortDate
import app.moneta.core.designsystem.component.parseShortDate
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.rate.ExchangeRate
import app.moneta.core.model.rate.RateSource
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.rates.ManualRates
import app.moneta.core.rates.RatesCalendar
import app.moneta.feature.currency.history.HistoryNotice
import app.moneta.feature.currency.history.ManualRateError
import app.moneta.feature.currency.history.parseManualRate
import app.moneta.feature.currency.ui.formatRateInput
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock

private const val UNDO_TEXT = "Курс изменён"

/** [rates] newest first. [date] is `null` while [dateText] is not a date a rate may be set for. */
internal data class CurrencyCardState(
    val currency: CurrencyCode,
    val today: LocalDate,
    val rates: List<ExchangeRate> = emptyList(),
    val dateText: String = formatShortDate(today),
    val date: LocalDate? = today,
    /** `null` — the field shows the stored rate of [date]. */
    val typed: String? = null,
    val dateError: String? = null,
    val rateError: ManualRateError? = null,
    val notice: HistoryNotice? = null,
) {
    val existing: ExchangeRate? get() = rates.firstOrNull { it.date == date }
    private val stored: String get() = existing?.let { formatRateInput(it.rate) }.orEmpty()
    val input: String get() = typed ?: stored
    val dirty: Boolean get() = typed != null && typed != stored
}

/** The card of one currency: the history of the last year and the manual rate of a day, each change undoable. */
internal class CurrencyCardViewModel(
    private val currency: CurrencyCode,
    private val repository: ExchangeRateRepository,
    private val manualRates: ManualRates,
    private val undo: UndoHistory,
    private val clock: Clock,
) : ViewModel() {
    private val today = RatesCalendar.today(clock)
    private val draft = MutableStateFlow(CurrencyCardState(currency, today))

    val state: StateFlow<CurrencyCardState> = combine(
        repository.observeRates(currency, RatesCalendar.AMD, today.minus(DatePeriod(years = 1)), today),
        draft,
    ) { rates, draft -> draft.copy(rates = rates.reversed()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), draft.value)

    fun onDate(text: String, date: LocalDate?) {
        draft.update { it.copy(dateText = text, date = date, dateError = null, rateError = null, notice = null) }
    }

    fun pick(date: LocalDate) = onDate(formatShortDate(date), date)

    fun onRate(text: String) {
        draft.update { it.copy(typed = text, rateError = null, notice = null) }
    }

    fun discard() {
        draft.value = CurrencyCardState(currency, today)
    }

    /** Answers with exactly one of the two; [onFailed] names the field at fault, `null` — the write itself failed. */
    fun save(onSaved: () -> Unit, onFailed: (field: String?) -> Unit) {
        val current = draft.value
        val typed = current.typed ?: return onSaved()
        val now = RatesCalendar.today(clock)
        val date = parseShortDate(current.dateText, now) { it <= now }
        if (date == null) {
            val error = when {
                current.dateText.isBlank() -> "Укажите дату"
                parseShortDate(current.dateText, now) != null -> "Курс на будущую дату задать нельзя"
                else -> "Не похоже на дату, например 24.12"
            }
            draft.value = current.copy(dateError = error)
            return onFailed("date")
        }
        val rate = parseManualRate(typed)
        if (rate == null || rate.scaled <= 0) {
            val error = if (rate == null) ManualRateError.NOT_A_NUMBER else ManualRateError.NOT_POSITIVE
            draft.value = current.copy(rateError = error)
            return onFailed("rate")
        }
        viewModelScope.launch {
            try {
                val previous = stored(date)
                manualRates.set(currency, date, rate)
                recordSet(date, previous, rate)
                draft.update { it.copy(typed = null, notice = null) }
                onSaved()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                draft.update { it.copy(notice = HistoryNotice.SAVE_FAILED) }
                onFailed(null)
            }
        }
    }

    /** «Вернуть официальный курс» of the chosen day. */
    fun clear() {
        val date = draft.value.date ?: return
        viewModelScope.launch {
            try {
                val previous = stored(date)?.takeIf { it.source == RateSource.MANUAL } ?: return@launch
                val reloaded = manualRates.clear(currency, date)
                recordClear(date, previous.rate)
                val failed = reloaded != null && reloaded.failed.isNotEmpty()
                draft.update { it.copy(typed = null, notice = HistoryNotice.OFFICIAL_NOT_LOADED.takeIf { failed }) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                draft.update { it.copy(notice = HistoryNotice.CLEAR_FAILED) }
            }
        }
    }

    private suspend fun stored(date: LocalDate): ExchangeRate? =
        repository.observeRates(currency, RatesCalendar.AMD, date, date).first().lastOrNull()

    // The undo outlives the card, so it needs no view model scope. It leaves alone a rate that is not the one written
    // here: the family has changed it since.
    private fun recordSet(date: LocalDate, previous: ExchangeRate?, written: FixedDecimal) {
        undo.record(UNDO_TEXT) {
            val now = stored(date)
            if (now?.source == RateSource.MANUAL && now.rate == written) {
                if (previous?.source == RateSource.MANUAL) {
                    manualRates.set(currency, date, previous.rate)
                } else {
                    manualRates.clear(currency, date)
                }
            }
        }
    }

    private fun recordClear(date: LocalDate, removed: FixedDecimal) {
        undo.record(UNDO_TEXT) {
            if (stored(date)?.source != RateSource.MANUAL) manualRates.set(currency, date, removed)
        }
    }
}
