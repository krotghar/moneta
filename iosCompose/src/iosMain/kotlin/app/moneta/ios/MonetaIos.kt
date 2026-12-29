package app.moneta.ios

import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.overspent
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.ios.IosTrace
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.common.JoinLinkInbox
import app.moneta.core.model.common.TodaySource
import app.moneta.feature.operations.di.operationsModule
import app.moneta.feature.operations.ios.IosEntryNavigator
import app.moneta.feature.operations.ios.IosEntryScreen
import app.moneta.feature.operations.ios.IosEntryTarget
import app.moneta.feature.operations.ios.IosFeedNavigator
import app.moneta.feature.operations.ios.IosFeedScreen
import app.moneta.feature.operations.ios.IosUncategorizedScreen
import app.moneta.feature.sync.di.syncFeatureModule
import app.moneta.feature.sync.ios.IosFamily
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.yearMonth
import org.koin.core.Koin
import org.koin.dsl.module

/** The strip above the tabs: the texts are ready to show, [free] is without a minus when the money is [lacking]. */
class BudgetStrip(val free: String, val lacking: Boolean, val overspent: String?, val overspentCount: Int, val spoken: String)

/** What the shell of the other platforms brings to the sections. */
private val shellModule = module {
    single { UndoHistory() }
    single { JoinLinkInbox() }
}

/** The one door of the native shell into the shared code: the graph of [MonetaCore] with the screens. The database lies in [directory]. */
class MonetaIos(directory: String, version: String?) {
    private val core = MonetaCore(databaseDirectory(directory), version, listOf(operationsModule, syncFeatureModule, shellModule) + demoModules)
        .also { it.shareGraph() }
    private val koin: Koin = core.koin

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

    /** The app is on the screen. */
    fun start() = core.start()

    /** The app has left the screen, see [MonetaCore.park]. */
    fun park(onEnd: () -> Unit): Parking = core.park(onEnd)

    fun syncInBackground(onEnd: (Boolean) -> Unit): BackgroundSync = core.syncInBackground(onEnd)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** For the measurements: called with every mark of the Compose screens. */
    fun trace(sink: (String) -> Unit) {
        IosTrace.sink = sink
    }

    val newOperation: IosEntryTarget = IosEntryTarget.New

    fun feed(navigator: IosFeedNavigator, onReady: () -> Unit) = IosFeedScreen(koin, navigator, onReady)

    fun entry(target: IosEntryTarget, navigator: IosEntryNavigator) = IosEntryScreen(koin, target, navigator)

    fun uncategorized(open: (IosEntryTarget) -> Unit) = IosUncategorizedScreen(koin, open)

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

    private fun strip(snapshot: BudgetSnapshot): BudgetStrip? {
        val month = (snapshot as? BudgetSnapshot.Ready)?.month as? BudgetMonth.Active ?: return null
        val over = month.overspent()
        val minus = -over.sumOf { it.available.total.amountMinor }
        val free = month.free.total
        val short = free.amountMinor < 0
        val freeText = formatAmount(if (short) -free else free, AmountSign.None)
        val overText = if (over.isEmpty()) null else formatAmount(minus, month.mainCurrency, AmountSign.None)
        return BudgetStrip(
            free = freeText,
            lacking = short,
            overspent = overText,
            overspentCount = over.size,
            spoken = listOfNotNull(
                "${if (short) "Не хватает" else "Свободно"} ${spokenAmount(freeText)}",
                overText?.let { "перерасход ${spokenAmount(it)}" },
            ).joinToString(", "),
        )
    }
}
