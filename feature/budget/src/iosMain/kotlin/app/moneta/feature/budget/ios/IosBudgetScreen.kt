package app.moneta.feature.budget.ios

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import app.moneta.core.designsystem.component.SkeletonKind
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.ios.Haptics
import app.moneta.core.designsystem.ios.IosScreen
import app.moneta.core.designsystem.ios.IosSkeleton
import app.moneta.core.designsystem.ios.reveal
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.TodaySource
import app.moneta.feature.budget.state.BudgetTableViewModel
import app.moneta.feature.budget.state.BudgetUiState
import app.moneta.feature.budget.state.BudgetViewModel
import app.moneta.feature.budget.ui.monthChoices
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth
import org.koin.core.Koin
import org.koin.core.parameter.parametersOf
import platform.UIKit.UIViewController
import kotlin.uuid.Uuid

/** The shared models under every screen of the section: they show one month and write through one queue. */
internal class BudgetModels(val koin: Koin, val month: BudgetViewModel, val writes: BudgetTableViewModel, val current: StateFlow<YearMonth>) {
    val ready: BudgetUiState.Ready? get() = month.state.value as? BudgetUiState.Ready
}

/** The month: the root of the tab. The other screens of the section are made by [screen]. */
class IosBudgetScreen(private val koin: Koin, private val navigator: IosBudgetNavigator) : IosScreen() {
    private val today = koin.get<TodaySource>().observeToday().map { it.yearMonth }.distinctUntilChanged()

    // At once, not from a coroutine: another section may open an envelope before the month itself has been shown.
    private val current = MutableStateFlow(runBlocking { today.first() })
    private val models = BudgetModels(
        koin,
        keep("month", koin.get<BudgetViewModel> { parametersOf(current.value) }),
        keep("writes", koin.get<BudgetTableViewModel>()),
        current,
    )
    private var quietOpen by mutableStateOf(false)

    /** The folded groups, for all the months. */
    private var collapsed by mutableStateOf(emptySet<CategoryId>())

    /** Until its row has come and is seen. */
    private var added by mutableStateOf<CategoryId?>(null)

    /** Set by the native side: the months above the list. */
    var onBar: (IosMonthBar) -> Unit = {}

    init {
        scope.launch { today.collect { current.value = it } }
        scope.launch { models.writes.messages.collect(navigator::showMessage) }
        scope.launch { models.month.errors.collect { navigator.showMessage("Не получилось: ${it.message.orEmpty()}") } }
        scope.launch { combine(models.month.selectedMonth, models.month.state, models.month.months, current, ::bar).collect { onBar(it) } }
    }

    private fun bar(selected: YearMonth, state: BudgetUiState, range: ClosedRange<YearMonth>?, current: YearMonth) = IosMonthBar(
        title = shortTitle(selected, current),
        canGoBack = range == null || selected > range.start,
        canGoForward = range == null || selected < range.endInclusive,
        months = monthChoices(range, selected).map { IosMonthChoice(RuDates.title(it), it == selected, it) },
        started = state !is BudgetUiState.NotConfigured,
    )

    fun previousMonth() = change { it.showPreviousMonth() }

    fun nextMonth() = change { it.showNextMonth() }

    fun select(choice: IosMonthChoice) = change { it.showMonth(choice.month) }

    /** Another section opens an envelope of this [month], «2026-12». */
    fun showMonth(month: String) {
        models.month.showMonth(YearMonth.parse(month))
    }

    /** It has no money yet and lies in «Без движения», folded by default. */
    fun showNewCategory(id: String) {
        quietOpen = true
        added = CategoryId(Uuid.parse(id))
    }

    private fun change(action: (BudgetViewModel) -> Unit) {
        action(models.month)
        Haptics.selection()
    }

    /** [host] — the stack the screen is in; [inSheet] — it lies over a form or is one. */
    fun screen(step: IosBudgetStep, host: IosBudgetNavigator, inSheet: Boolean): IosBudgetPage {
        val id = step.id?.let { CategoryId(Uuid.parse(it)) }
        return when (step.place) {
            IosBudgetPlace.Envelope -> IosEnvelopePage(models, requireNotNull(id), host)
            IosBudgetPlace.Details -> IosDetailsPage(models, requireNotNull(id), host, inSheet)
            IosBudgetPlace.Move -> IosMovePage(models, requireNotNull(id), step.intent, step.fromFree, host)
            IosBudgetPlace.Assign -> IosAssignPage(models, host)
            IosBudgetPlace.Free, IosBudgetPlace.Overspent, IosBudgetPlace.Expected -> IosListPage(models, step.place, host)
            IosBudgetPlace.MoveFrom, IosBudgetPlace.MoveTo -> error("Opened by the move: IosBudgetPage.pick")
        }
    }

    private val actions = MonthActions(
        open = navigator::open,
        uncategorized = navigator::openUncategorized,
        newExpense = { navigator.newExpense(it.value.toString()) },
        toggleQuiet = { quietOpen = !quietOpen },
        start = { month -> models.month.startBudget(month) },
        addCategory = navigator::addCategory,
        toggleGroup = { collapsed = if (it in collapsed) collapsed - it else collapsed + it },
        editCategories = navigator::openCategories,
        chooseCurrency = navigator::openCurrency,
    )

    override val controller: UIViewController = content {
        val state by models.month.state.collectAsState()
        val current by this@IosBudgetScreen.current.collectAsState()
        val items = remember(state, current, quietOpen, collapsed) {
            when (val shown = state) {
                BudgetUiState.Loading -> emptyList()
                is BudgetUiState.NotConfigured -> notStartedItems(shown, current, actions)
                is BudgetUiState.Ready -> monthItems(shown, current, quietOpen, collapsed, actions)
            }
        }
        val list = rememberLazyListState()
        val density = LocalDensity.current
        LaunchedEffect(added, items) {
            val row = added?.let { id -> items.indexOfFirst { it.key == envelopeKey(id) } } ?: return@LaunchedEffect
            if (row < 0) return@LaunchedEffect
            // The list measures its new rows in the next frames.
            repeat(2) { withFrameNanos {} }
            link.reveal(row, list, density)
            added = null
        }
        if (state == BudgetUiState.Loading) IosSkeleton(link, SkeletonKind.Envelopes) else BudgetList(link, items, list)
    }
}

/** «Декабрь», «дек 2025» when it is not the year of [current]. */
internal fun shortTitle(month: YearMonth, current: YearMonth): String = RuDates.monthCompact(month, current.year)

/** A screen of the section over the month. */
abstract class IosBudgetPage internal constructor() : IosScreen() {
    /** The keypad under the content; `null` — there is none. */
    open val keypad: UIViewController? = null

    /** Stands at the bottom of its view: the native side moves the keys a little for VoiceOver to learn where they are. */
    protected fun keys(content: @Composable () -> Unit): UIViewController = content(sheet = true) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) { content() }
    }

    private var last: IosBudgetBar? = null

    /** Set by the native side; it gets the last bar at once. */
    var onBar: (IosBudgetBar) -> Unit = {}
        set(value) {
            field = value
            last?.let(value)
        }

    protected fun show(bar: IosBudgetBar) {
        last = bar
        onBar(bar)
    }

    /** ✓ of the bar. */
    open fun save() = Unit

    /** The list of the ends of a move for one side, pushed over it; [onPicked] — a choice was made. */
    open fun pick(place: IosBudgetPlace, onPicked: () -> Unit): IosBudgetPage = error("Only a move has ends")
}
