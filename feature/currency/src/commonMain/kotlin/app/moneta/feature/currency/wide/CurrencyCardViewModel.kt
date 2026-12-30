package app.moneta.feature.currency.wide

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.designsystem.component.formatShortDate
import app.moneta.core.designsystem.component.parseShortDate
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.designsystem.undo.UndoRefused
import app.moneta.core.model.common.TodaySource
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlin.coroutines.cancellation.CancellationException

private const val UNDO_TEXT = "Курс изменён"
private const val CHANGED_SINCE = "Не вернуть: курс с тех пор изменили"
private const val OFFICIAL_GONE = "Ручной курс убран, но официальный не загрузился. Он подтянется при следующем обновлении"

/** [rates] newest first. [date] is `null` while [dateText] is not a date a rate may be set for. */
internal data class CurrencyCardState(
    val currency: CurrencyCode,
    val today: LocalDate,
    val rates: List<ExchangeRate> = emptyList(),
    val dateText: String = "",
    val date: LocalDate? = null,
    /** `null` — the field shows the stored rate of [date]. */
    val typed: String? = null,
    /** The day [typed] was typed for; `null` — no day was chosen then. */
    val typedFor: LocalDate? = null,
    val dateError: String? = null,
    val rateError: ManualRateError? = null,
    val notice: HistoryNotice? = null,
    /** The date field is as the card opened it: it follows the day. */
    val dateUntouched: Boolean = true,
) {
    val existing: ExchangeRate? get() = rates.firstOrNull { it.date == date }

    /** The stored rate of [date] as the field shows it, rounded. */
    val stored: String get() = existing?.let { formatRateInput(it.rate) }.orEmpty()

    // A rate typed for one day is not shown, nor saved, under another: the label and the number stay together.
    private val edit: String? get() = typed?.takeIf { typedFor == null || date == null || date == typedFor }
    val input: String get() = edit ?: stored
    val dirty: Boolean get() = edit != null && edit != stored
}

/** The card of one currency: the history of the last year and the manual rate of a day, each change undoable. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class CurrencyCardViewModel(
    private val currency: CurrencyCode,
    private val repository: ExchangeRateRepository,
    private val manualRates: ManualRates,
    private val undo: UndoHistory,
    days: TodaySource,
) : ViewModel() {
    // The day of the app, in Yerevan; it arrives at once, before anything is shown.
    private val draft = MutableStateFlow(CurrencyCardState(currency, LocalDate(1970, 1, 1)))

    /** The rates are part of the draft: what is typed is compared with the rate shown at that very moment. */
    val state: StateFlow<CurrencyCardState> = draft

    init {
        viewModelScope.launch {
            days.observeToday()
                .flatMapLatest { day ->
                    repository.observeRates(currency, RatesCalendar.AMD, day.minus(DatePeriod(years = 1)), day)
                        .map { day to it.reversed() }
                }
                .collect { (day, rates) -> draft.update { it.onDay(day).copy(rates = rates) } }
        }
    }

    private fun CurrencyCardState.onDay(day: LocalDate) =
        if (dateUntouched) copy(today = day, dateText = formatShortDate(day), date = day) else copy(today = day)

    fun onDate(text: String, date: LocalDate?) {
        draft.update { it.copy(dateText = text, date = date, dateError = null, rateError = null, notice = null, dateUntouched = false) }
    }

    fun pick(date: LocalDate) = onDate(formatShortDate(date), date)

    /** The shown rate typed again is no edit: it is rounded and must not become a manual one. */
    fun onRate(text: String) {
        draft.update {
            val typed = text.takeIf { _ -> text != it.stored }
            it.copy(typed = typed, typedFor = it.date.takeIf { typed != null }, rateError = null, notice = null)
        }
    }

    fun discard() {
        draft.update { CurrencyCardState(currency, it.today, rates = it.rates).onDay(it.today) }
    }

    /** Answers with exactly one of the two; [onFailed] names the field at fault, `null` — the write itself failed. */
    fun save(onSaved: () -> Unit, onFailed: (field: String?) -> Unit) {
        val current = draft.value
        if (!current.dirty) return onSaved()
        val typed = current.input
        val now = current.today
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
            // A card closed in the middle must not leave a rate written and no way to take it back.
            val written = withContext(NonCancellable) {
                try {
                    val previous = stored(date)
                    manualRates.set(currency, date, rate)
                    recordSet(date, previous, rate)
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Throwable: a failure in the browser's database is not an Exception.
                    false
                }
            }
            if (written) {
                draft.update { it.copy(typed = null, typedFor = null, notice = null) }
                onSaved()
            } else {
                draft.update { it.copy(notice = HistoryNotice.SAVE_FAILED) }
                onFailed(null)
            }
        }
    }

    /** «Вернуть официальный курс» of the chosen day. */
    fun clear(onEnd: () -> Unit = {}) {
        val date = draft.value.date ?: return
        viewModelScope.launch {
            // The removal and the download after it are one call: neither it nor the undo ends with the card.
            withContext(NonCancellable) {
                try {
                    val previous = stored(date)?.takeIf { it.source == RateSource.MANUAL } ?: return@withContext
                    // Before the download: what is typed while it runs stays.
                    draft.update { if (it.typedFor == date) it.copy(typed = null, typedFor = null) else it }
                    val failed = removeManual(date, previous.rate)
                    draft.update { it.copy(notice = HistoryNotice.OFFICIAL_NOT_LOADED.takeIf { failed }) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    draft.update { it.copy(notice = HistoryNotice.CLEAR_FAILED) }
                }
            }
            onEnd()
        }
    }

    /**
     * Removes the manual rate and records the undo as soon as the rate is gone, without waiting for the official one to
     * be downloaded. Returns `true` when the download failed.
     */
    private suspend fun removeManual(date: LocalDate, removed: FixedDecimal): Boolean = coroutineScope {
        var recorded = false
        fun record() {
            if (recorded) return
            recorded = true
            recordClear(date, removed)
        }
        val gone = launch {
            dayRates(date).first { rates -> rates.none { it.source == RateSource.MANUAL } }
            record()
        }
        try {
            val reloaded = manualRates.clear(currency, date)
            reloaded != null && reloaded.failed.isNotEmpty()
        } finally {
            if (stored(date)?.source != RateSource.MANUAL) record()
            gone.cancel()
        }
    }

    private fun dayRates(date: LocalDate) = repository.observeRates(currency, RatesCalendar.AMD, date, date)

    private suspend fun stored(date: LocalDate): ExchangeRate? = dayRates(date).first().lastOrNull()

    // The undo outlives the card, so it needs no view model scope. It leaves alone a rate that is not the one written
    // here: the family has changed it since.
    private fun recordSet(date: LocalDate, previous: ExchangeRate?, written: FixedDecimal) {
        undo.record(UNDO_TEXT, "Вернули: курс ${currency.value} на ${RuDates.dayMonth(date)}") {
            val now = stored(date)
            if (now?.source != RateSource.MANUAL || now.rate != written) throw UndoRefused(CHANGED_SINCE)
            if (previous?.source == RateSource.MANUAL) {
                manualRates.set(currency, date, previous.rate)
            } else {
                // An official rate cannot be written back by hand: it is downloaded again, or waits for a refresh.
                val reloaded = manualRates.clear(currency, date)
                val failed = reloaded != null && reloaded.failed.isNotEmpty()
                if (failed || previous != null && stored(date) == null) throw UndoRefused(OFFICIAL_GONE, partial = true)
            }
        }
    }

    private fun recordClear(date: LocalDate, removed: FixedDecimal) {
        undo.record(UNDO_TEXT, "Вернули: курс ${currency.value} на ${RuDates.dayMonth(date)}") {
            val now = stored(date)
            if (now?.source == RateSource.MANUAL) {
                if (now.rate != removed) throw UndoRefused(CHANGED_SINCE)
            } else {
                manualRates.set(currency, date, removed)
            }
        }
    }
}
