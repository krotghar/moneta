package app.moneta.feature.widgets

import android.content.Context
import app.moneta.core.budget.BudgetHealth
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.PlannerExpectedRecurring
import app.moneta.core.database.AndroidDatabasePlatform
import app.moneta.core.database.databaseModule
import app.moneta.core.model.common.AppCalendar
import app.moneta.core.model.common.TodaySource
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
import org.koin.core.context.GlobalContext
import org.koin.dsl.koinApplication
import kotlin.time.Clock

/**
 * Runs [block] with the budget service: the one of the app graph while it is alive, otherwise (the process was started
 * for a widget, no activity) a private graph over its own database connection, closed right after the read.
 */
internal suspend fun <T> withBudget(context: Context, block: suspend (BudgetService, TodaySource) -> T): T {
    val shared = GlobalContext.getOrNull()
    if (shared != null) return block(shared.get(), shared.get())
    val app = koinApplication { modules(databaseModule(AndroidDatabasePlatform(context.applicationContext))) }
    try {
        val k = app.koin
        val today = k.get<TodaySource>()
        val service = BudgetService(
            settings = k.get(),
            accounts = k.get(),
            categories = k.get(),
            operations = k.get(),
            budget = k.get(),
            rates = k.get(),
            expectedRecurring = PlannerExpectedRecurring(k.get(), k.get()),
            recurringPlanner = k.get(),
            today = today,
            computeDispatcher = Dispatchers.Default,
        )
        return block(service, today)
    } finally {
        app.close()
    }
}

private suspend fun todayOf(today: TodaySource): LocalDate = today.observeToday().first()

internal suspend fun loadPace(context: Context): PaceInput = try {
    withBudget(context) { service, today ->
        val day = todayOf(today)
        paceInputOf(service.observeMonth(YearMonth(day.year, day.month)).first(), day)
    }
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    emptyPace()
}

internal suspend fun loadFree(context: Context): Pair<BudgetHealth, LocalDate> = try {
    withBudget(context) { service, today -> service.observeHealth().first() to todayOf(today) }
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    BudgetHealth.NotStarted to currentDay()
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

internal suspend fun paceFor(context: Context, stamp: Long): PaceInput = paceCache.get(stamp) { loadPace(context) }

internal suspend fun freeFor(context: Context, stamp: Long): Pair<BudgetHealth, LocalDate> =
    freeCache.get(stamp) { loadFree(context) }

internal suspend fun stampOf(context: Context, id: GlanceId): Long =
    getAppWidgetState<Preferences>(context, PreferencesGlanceStateDefinition, id)[REFRESH_STAMP] ?: 0L
