package app.moneta.feature.widgets

import android.content.Context
import android.util.Log
import app.moneta.core.budget.BudgetService
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.repository.AccountRepository
import app.moneta.feature.backup.settings.ColorSourcePreference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import kotlinx.datetime.YearMonth

/**
 * Watches what the widgets show while the app process is alive and redraws them after a change: an edit, a sync pull,
 * a day or month change. One subscription to the month snapshot gives both budget widgets' keys, next to the budget
 * accounts. The first value is skipped: the widget has drawn it already; after a failure the flow is subscribed again.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
internal class WidgetRefreshObserver(context: Context, budget: BudgetService, today: TodaySource, accounts: AccountRepository, colorSource: ColorSourcePreference) {
    private val appContext = context.applicationContext

    // The observer is created eagerly with the app graph: nothing thrown by the budget flow may reach the process.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> Log.e(TAG, "Widget refresh observer stopped", e) })

    init {
        scope.launch {
            var first = true
            today.observeToday()
                .flatMapLatest { day ->
                    combine(
                        budget.observeMonth(YearMonth(day.year, day.month)),
                        combine(accounts.observeAccounts(includeArchived = false), accounts.observeBalances(asOf = day), ::accountLinesOf),
                    ) { snapshot, lines -> widgetDataKeyOf(snapshot, day, lines) }
                }
                .distinctUntilChanged()
                .retryWhen { cause, attempt ->
                    if (cause is CancellationException) {
                        false
                    } else {
                        Log.w(TAG, "Widget data flow failed, retry #$attempt", cause)
                        delay(retryDelayMillis(attempt))
                        true
                    }
                }
                .filter {
                    val skip = first
                    first = false
                    !skip
                }
                .debounce(500)
                .collect {
                    try {
                        MonetaWidgets.refreshAll(appContext)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // A failed redraw must not stop the watching.
                        Log.w(TAG, "Widget redraw failed", e)
                    }
                }
        }

        scope.launch {
            colorSource.observe().drop(1).distinctUntilChanged().collect {
                try {
                    MonetaWidgets.refreshAll(appContext)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Widget redraw after a colors change failed", e)
                }
            }
        }
    }

    private companion object {
        const val TAG = "MonetaWidgets"
    }
}
