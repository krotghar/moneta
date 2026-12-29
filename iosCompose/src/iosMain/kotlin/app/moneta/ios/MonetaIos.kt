package app.moneta.ios

import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.ExpectedRecurringSource
import app.moneta.core.budget.PlannerExpectedRecurring
import app.moneta.core.budget.overspent
import app.moneta.core.database.IosDatabasePlatform
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.ios.IosTrace
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.common.TodaySource
import app.moneta.core.rates.di.ratesModule
import app.moneta.feature.operations.di.operationsModule
import app.moneta.feature.operations.ios.IosEntryNavigator
import app.moneta.feature.operations.ios.IosEntryScreen
import app.moneta.feature.operations.ios.IosEntryTarget
import app.moneta.feature.operations.ios.IosFeedNavigator
import app.moneta.feature.operations.ios.IosFeedScreen
import app.moneta.feature.operations.ios.IosUncategorizedScreen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.datetime.yearMonth
import org.koin.core.Koin
import org.koin.core.context.startKoin
import org.koin.dsl.module

/** The strip above the tabs: the texts are ready to show, [free] is without a minus when the money is [lacking]. */
class BudgetStrip(val free: String, val lacking: Boolean, val overspent: String?, val overspentCount: Int, val spoken: String)

/** What the other sections of the app bring on Android: the budget screens are not in the probe. */
private val shellModule = module {
    single { UndoHistory() }
    single<ExpectedRecurringSource> { PlannerExpectedRecurring(get(), get()) }
    single { BudgetService(get(), get(), get(), get(), get(), get(), get(), get(), get(), Dispatchers.Default) }
}

/** The one door of the native shell into the shared code. */
class MonetaIos {
    private val koin: Koin = startKoin {
        modules(databaseModule(IosDatabasePlatform()), ratesModule, operationsModule, shellModule)
        modules(demoModules)
    }.koin.also(::fillDemo)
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
