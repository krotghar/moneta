package app.moneta.feature.widgets

import android.content.Context
import app.moneta.core.budget.BudgetHealth
import app.moneta.core.budget.BudgetService
import app.moneta.core.model.common.AppCalendar
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.repository.AccountRepository
import androidx.datastore.preferences.core.Preferences
import androidx.glance.GlanceId
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.todayIn
import org.koin.core.Koin
import org.koin.core.context.GlobalContext
import kotlin.time.Clock

/** The app graph: started by the `Application` of the process, also when it was started for a widget. */
private val graph: Koin get() = GlobalContext.get()

private suspend fun <T> withBudget(block: suspend (BudgetService, TodaySource) -> T): T =
    block(graph.get(), graph.get())

private suspend fun todayOf(today: TodaySource): LocalDate = today.observeToday().first()

internal suspend fun loadPace(): PaceInput = try {
    withBudget { service, today ->
        val day = todayOf(today)
        paceInputOf(service.observeMonth(YearMonth(day.year, day.month)).first(), day)
    }
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    emptyPace()
}

internal suspend fun loadFree(): Pair<BudgetHealth, LocalDate> = try {
    withBudget { service, today -> service.observeHealth().first() to todayOf(today) }
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    BudgetHealth.NotStarted to currentDay()
}

internal suspend fun loadAccounts(): List<AccountLine> = try {
    val day = todayOf(graph.get())
    val repo = graph.get<AccountRepository>()
    accountLinesOf(repo.observeAccounts(includeArchived = false).first(), repo.observeBalances(asOf = day).first())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    emptyList()
}

private fun emptyPace(): PaceInput {
    val day = currentDay()
    return PaceInput.Empty(YearMonth(day.year, day.month))
}

private fun currentDay(): LocalDate = Clock.System.todayIn(AppCalendar.timeZone)

private val cacheScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

private const val CACHE_TTL_MILLIS = 10_000L

/** Shared by all compositions of a widget: one budget calculation per refresh stamp, not one per size. */
private val paceCache = StampedCache<PaceInput>(cacheScope, CACHE_TTL_MILLIS, System::currentTimeMillis)
private val freeCache = StampedCache<Pair<BudgetHealth, LocalDate>>(cacheScope, CACHE_TTL_MILLIS, System::currentTimeMillis)

private val accountsCache = StampedCache<List<AccountLine>>(cacheScope, CACHE_TTL_MILLIS, System::currentTimeMillis)

internal suspend fun paceFor(stamp: Long): PaceInput = paceCache.get(stamp) { loadPace() }

internal suspend fun freeFor(stamp: Long): Pair<BudgetHealth, LocalDate> = freeCache.get(stamp) { loadFree() }

internal suspend fun accountsFor(stamp: Long): List<AccountLine> = accountsCache.get(stamp) { loadAccounts() }

internal suspend fun stampOf(context: Context, id: GlanceId): Long =
    getAppWidgetState<Preferences>(context, PreferencesGlanceStateDefinition, id)[REFRESH_STAMP] ?: 0L
