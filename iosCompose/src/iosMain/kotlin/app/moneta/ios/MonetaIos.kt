package app.moneta.ios

import app.moneta.core.budget.BudgetHealth
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.budget.overspent
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.recurring.RecurringPlanner
import app.moneta.feature.sync.ios.IosFamily
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.yearMonth
import org.koin.core.Koin

/** The strip above the tabs: the texts are ready to show, [free] is without a minus when the money is [lacking]. */
class BudgetStrip(val free: String, val lacking: Boolean, val overspent: String?, val spoken: String)

/** The dot on the tab of the budget, see [BudgetHealth]; [spoken] — in the words of the other platforms. */
enum class BudgetLight(val spoken: String) {
    Ok("всё в порядке"),
    Overspent("есть перерасход, покройте"),
    Short("денег не хватает"),
}

/**
 * The shared code for the native shell, one per process. A section adds its own entry beside this class,
 * `class BudgetIos(moneta: MonetaIos)`, and takes what it needs from [koin]. The database lies in [directory], which the app shares with
 * its widgets.
 */
class MonetaIos(directory: String, version: String?) {
    private val core = MonetaCore(databaseDirectory(directory), version, sectionModules() + demoModules).also { it.shareGraph() }
    internal val koin: Koin = core.koin

    /** Why the database did not open; then nothing else here may be used. */
    val failure: String? = runBlocking {
        try {
            core.open()
            fillDemo(koin)
            null
        } catch (e: Exception) {
            e.message ?: e::class.simpleName ?: "?"
        }
    }

    val family: IosFamily by lazy { IosFamily(koin) }

    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val undo: UndoHistory = koin.get()

    /** The app is on the screen. */
    fun start() = core.start()

    /** The app has left the screen, see [MonetaCore.park]. */
    fun park(onEnd: () -> Unit): Parking = core.park(onEnd)

    /** Adds [block] to what is done before the app is suspended. */
    internal fun beforeRest(block: suspend () -> Unit) {
        val before = core.beforeRest
        core.beforeRest = {
            before()
            block()
        }
    }

    fun syncInBackground(onEnd: (Boolean) -> Unit): BackgroundSync = core.syncInBackground(onEnd)

    /** Calls [onChange] with every new state of the budget, `null` while there is none. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeBudget(onChange: (BudgetStrip?) -> Unit) {
        if (failure != null) return
        val budget = koin.get<BudgetService>()
        koin.get<TodaySource>().observeToday()
            .flatMapLatest { budget.observeMonth(it.yearMonth) }
            .onEach { onChange(strip(it)) }
            .launchIn(scope)
    }

    /** Calls [onChange] with every new light of the budget, `null` while it is not started. */
    fun observeLight(onChange: (BudgetLight?) -> Unit) {
        if (failure != null) return
        koin.get<BudgetService>().observeHealth().catch { emit(BudgetHealth.NotStarted) }.map(::light).distinctUntilChanged().onEach { onChange(it) }.launchIn(scope)
    }

    private fun light(health: BudgetHealth): BudgetLight? = when (health) {
        BudgetHealth.NotStarted -> null
        is BudgetHealth.Tracked -> when (health.status) {
            BudgetHealth.Status.Ok -> BudgetLight.Ok
            BudgetHealth.Status.Overspent -> BudgetLight.Overspent
            BudgetHealth.Status.Short -> BudgetLight.Short
        }
    }

    /** Calls [onChange] with the number of the payments that wait for «Провести». */
    fun observeAwaiting(onChange: (Int) -> Unit) {
        if (failure != null) return
        koin.get<RecurringPlanner>().observeAwaiting().onEach { onChange(it.size) }.launchIn(scope)
    }

    /** [onChange] — what the arrow in the bar takes back, `null` when there is nothing; [onRefused] — why it could not. */
    fun observeUndo(onChange: (String?) -> Unit, onRefused: (String) -> Unit) {
        undo.notice.onEach { notice ->
            // What was taken back is seen on the screen itself; a refusal has to be said.
            if (notice != null && (notice.isRetry || !notice.canUndo && !notice.done)) onRefused(notice.text)
            onChange(notice?.takeIf { it.canUndo && !it.isRetry }?.text)
        }.launchIn(scope)
    }

    fun undoLast() {
        val notice = undo.notice.value ?: return
        scope.launch { undo.undo(notice) }
    }

    /** The screen where it was done is left: the arrow goes. */
    fun dropUndo() {
        undo.notice.value?.let(undo::dismiss)
    }

    private fun strip(snapshot: BudgetSnapshot): BudgetStrip? {
        val month = (snapshot as? BudgetSnapshot.Ready)?.month as? BudgetMonth.Active ?: return null
        val over = month.overspent()
        val minus = -over.sumOf { it.available.total.amountMinor }
        val free = month.free.total
        val lacking = free.amountMinor < 0
        val freeText = formatAmount(if (lacking) -free else free, AmountSign.None)
        val overText = if (over.isEmpty()) null else formatAmount(minus, month.mainCurrency, AmountSign.None)
        return BudgetStrip(
            free = freeText,
            lacking = lacking,
            overspent = overText,
            spoken = listOfNotNull(
                "${if (lacking) "Не хватает" else "Свободно"} ${spokenAmount(freeText)}",
                overText?.let { "перерасход ${spokenAmount(it)}" },
            ).joinToString(", "),
        )
    }
}
