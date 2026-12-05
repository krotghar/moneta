package app.moneta.feature.analytics.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.AnalyticsState
import app.moneta.core.analytics.PeriodClip
import app.moneta.core.analytics.clip
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.recurring.RecurringPatternKey
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.datetime.yearMonth

sealed interface ReportState<out T> {
    data object Loading : ReportState<Nothing>

    /** The main currency is not chosen: nothing can be converted yet. */
    data object NotConfigured : ReportState<Nothing>

    data class Ready<T>(val data: ReportData<T>) : ReportState<T>
}

/** One computed report with everything a screen needs to show it. */
class ReportData<T>(
    val book: AnalyticsBook,
    val period: AnalyticsPeriod,
    val clip: PeriodClip,
    val refs: AnalyticsRefs,
    val report: T,
) {
    val today get() = book.today
}

/**
 * The model of one analytics screen: the shared book × the tab period × the screen's own [params] (base of the
 * comparison, a tag, a span…) → [compute], run on [computeDispatcher] as the domain asks.
 */
class ReportViewModel<P, T>(
    private val session: AnalyticsSession,
    initialParams: P,
    computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val compute: (book: AnalyticsBook, period: AnalyticsPeriod, params: P) -> T,
) : ViewModel() {
    private val paramsState = MutableStateFlow(initialParams)
    val params: StateFlow<P> = paramsState

    val state: StateFlow<ReportState<T>> = combine(session.book, session.period, paramsState, session.refs) { state, chosen, params, refs ->
        when (state) {
            AnalyticsState.NotConfigured -> ReportState.NotConfigured
            is AnalyticsState.Ready -> {
                val book = state.book
                val period = effectivePeriod(chosen, book)
                ReportState.Ready(ReportData(book, period, period.clip(book.today), refs, compute(book, period, params)))
            }
        }
    }.flowOn(computeDispatcher).stateIn(
        viewModelScope,
        // Watched as long as the session keeps its book, then started again from loading: never an old report.
        SharingStarted.WhileSubscribed(AnalyticsSession.KEEP_BOOK_MILLIS, replayExpirationMillis = 0),
        ReportState.Loading,
    )

    fun updateParams(change: (P) -> P) = paramsState.update(change)

    fun setPeriod(period: AnalyticsPeriod) = session.setPeriod(period)

    fun hidePattern(key: RecurringPatternKey) {
        session.hidePattern(key)
    }

    fun unhidePattern(key: RecurringPatternKey) {
        session.unhidePattern(key)
    }

    fun setCountInSavings(id: AccountId, value: Boolean) {
        session.setCountInSavings(id, value)
    }
}

/** The tab period, or the current month; a period that would start after today falls back to the current month. */
internal fun effectivePeriod(chosen: AnalyticsPeriod?, book: AnalyticsBook): AnalyticsPeriod {
    val current = AnalyticsPeriod.Month(book.today.yearMonth)
    return if (chosen == null || chosen.from > book.today) current else chosen
}
