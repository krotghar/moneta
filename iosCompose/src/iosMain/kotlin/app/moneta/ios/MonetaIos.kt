package app.moneta.ios

import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.budget.overspent
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.common.TodaySource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.datetime.yearMonth
import org.koin.core.Koin
import org.koin.core.context.startKoin

/** The strip above the tabs: the texts are ready to show, [free] is without a minus when the money is [lacking]. */
class BudgetStrip(val free: String, val lacking: Boolean, val overspent: String?, val overspentCount: Int, val spoken: String)

/**
 * The shared code for the native shell, one per process. A section adds its own entry beside this class,
 * `class BudgetIos(moneta: MonetaIos)`, and takes what it needs from [koin].
 */
class MonetaIos {
    internal val koin: Koin = startKoin { modules(appModules() + demoModules) }.koin.also(::fillDemo)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val undo: UndoHistory = koin.get()

    /** Calls [onChange] with every new state of the budget, `null` while there is none. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeBudget(onChange: (BudgetStrip?) -> Unit) {
        val budget = koin.get<BudgetService>()
        koin.get<TodaySource>().observeToday()
            .flatMapLatest { budget.observeMonth(it.yearMonth) }
            .onEach { onChange(strip(it)) }
            .launchIn(scope)
    }

    /** [onChange] — what the arrow in the bar takes back, `null` when there is nothing; [onRefused] — why it could not. */
    fun observeUndo(onChange: (String?) -> Unit, onRefused: (String) -> Unit) {
        undo.notice.onEach { notice ->
            // What was taken back is seen on the screen itself; a refusal has to be said.
            if (notice != null && (notice.isRetry || !notice.canUndo && DONE.none(notice.text::startsWith))) onRefused(notice.text)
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
            overspentCount = over.size,
            spoken = listOfNotNull(
                "${if (lacking) "Не хватает" else "Свободно"} ${spokenAmount(freeText)}",
                overText?.let { "перерасход ${spokenAmount(it)}" },
            ).joinToString(", "),
        )
    }

    private companion object {
        /** How the texts of a done undo begin. */
        val DONE = listOf("Вернули", "Отменено")
    }
}
