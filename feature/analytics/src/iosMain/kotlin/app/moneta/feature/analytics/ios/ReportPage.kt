package app.moneta.feature.analytics.ios

import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.designsystem.component.SkeletonKind
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.ios.Haptics
import app.moneta.core.designsystem.ios.IosSkeleton
import app.moneta.core.designsystem.ios.LinkedList
import app.moneta.core.designsystem.ios.MenuChoice
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.quickPeriods
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.recurring.RecurringPatternKey
import app.moneta.feature.analytics.state.ReportData
import app.moneta.feature.analytics.state.ReportState
import app.moneta.feature.analytics.state.ReportViewModel
import app.moneta.feature.analytics.state.canGoNext
import app.moneta.feature.analytics.state.canGoPrevious
import app.moneta.feature.analytics.state.label
import app.moneta.feature.analytics.state.toPeriod
import app.moneta.feature.analytics.ui.noun
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth
import org.koin.core.Koin
import platform.UIKit.UIViewController

/** The lines of a report as they are added; the cards know their corners from [rows]. */
internal class ReportLines {
    val items = mutableListOf<ReportItem>()

    operator fun ReportItem.unaryPlus() {
        items += this
    }

    fun header(key: String, title: String, total: String? = null) = +ReportItem.Header(key, title, total)

    fun rows(rows: List<RowUi>) = rows.forEachIndexed { index, row -> +ReportItem.Row(row, RowPlace.of(index, rows.size)) }

    fun gap(key: String, height: Float = 16f) = +ReportItem.Gap(key, height)
}

/**
 * One report: the shared model of the Android screen and the lines made of its data. [periods] — the report is of the period of the
 * tab, its bar stands first; [onPeriod] — what another period does to the params; [title] — for a report named by its data.
 */
internal class ReportPage<P, T>(
    koin: Koin,
    initial: P,
    private val navigator: IosAnalyticsNavigator,
    compute: (book: AnalyticsBook, period: AnalyticsPeriod, params: P) -> T,
    private val periods: Boolean = true,
    title: ((ReportData<T>) -> String)? = null,
    private val onPeriod: ((P, AnalyticsPeriod) -> P)? = null,
    private val build: ReportLines.(data: ReportData<T>, params: P, page: ReportPage<P, T>) -> Unit,
) : IosReportScreen() {
    private val model = keep("report", ReportViewModel(koin.get(), initial, compute = compute))

    init {
        if (title != null) scope.launch { ready { title(it) }.collect { this@ReportPage.title = it } }
        if (onPeriod != null) scope.launch { ready { it.period }.collect { period -> update { onPeriod(it, period) } } }
    }

    private fun <V> ready(value: (ReportData<T>) -> V) =
        model.state.filterIsInstance<ReportState.Ready<T>>().map { value(it.data) }.distinctUntilChanged()

    fun update(change: (P) -> P) = model.updateParams(change)

    fun setCountInSavings(id: AccountId, value: Boolean) = model.setCountInSavings(id, value)

    fun hidePattern(key: RecurringPatternKey) = model.hidePattern(key)

    fun unhidePattern(key: RecurringPatternKey) = model.unhidePattern(key)

    fun choose(change: (P) -> P) {
        Haptics.selection()
        update(change)
    }

    /** Of the whole tab: the other reports show it too. */
    fun setPeriod(period: AnalyticsPeriod) {
        Haptics.selection()
        model.setPeriod(period)
    }

    private fun lines(state: ReportState<T>, params: P): List<ReportItem> = when (state) {
        ReportState.Loading -> emptyList()
        ReportState.NotConfigured -> listOf(nothing())
        is ReportState.Ready -> ReportLines().apply {
            val data = state.data
            if (data.book.isEmpty) return@apply +nothing()
            if (periods) +periodBar(data)
            build(data, params, this@ReportPage)
        }.items
    }

    private fun nothing() = ReportItem.Empty("empty", "insights", "Пока нечего считать", "Добавить операцию", navigator::newOperation)

    private fun periodBar(data: ReportData<T>): ReportItem.Period {
        val period = data.period
        return ReportItem.Period(
            label = periodText(period, data.today),
            previous = { setPeriod(period.shift(-1)) }.takeIf { period.canGoPrevious(data.book.historyStart) },
            next = { setPeriod(period.shift(1)) }.takeIf { period.canGoNext(data.today) },
            choices = periodChoices(period, data.book.historyStart, data.today, ::setPeriod) { choosePeriod(period, data.today) },
            unit = period.noun().nominative,
        )
    }

    private fun choosePeriod(period: AnalyticsPeriod, today: LocalDate) {
        val to = minOf(period.to, today)
        navigator.choosePeriod(
            IosPeriodRequest(minOf(period.from, to).toString(), to.toString(), today.toString()) { from, till ->
                setPeriod(AnalyticsPeriod.Custom(LocalDate.parse(from), LocalDate.parse(till)))
            },
        )
    }

    override val controller: UIViewController = content {
        val state by model.state.collectAsState()
        val params by model.params.collectAsState()
        val lines = remember(state, params) { lines(state, params) }
        CompositionLocalProvider(LocalScrollLink provides link) {
            if (state == ReportState.Loading) {
                IosSkeleton(link, SkeletonKind.Charts)
            } else {
                LinkedList(link, lines) {
                    items(lines, key = { it.key }, contentType = { it::class }) { ReportItemView(it) }
                }
            }
        }
    }
}

/** «Декабрь», «Декабрь 2025» when it is not the year of [current]. */
internal fun monthLabel(month: YearMonth, current: YearMonth): String =
    RuDates.monthName(month, current.year)

/** Quarters, years, a period of one's own, then the months: all that have begun and are in the history. */
internal fun periodChoices(
    shown: AnalyticsPeriod,
    historyStart: LocalDate?,
    today: LocalDate,
    onChoose: (AnalyticsPeriod) -> Unit,
    onCustom: () -> Unit,
): List<MenuChoice> {
    val start = minOf(historyStart ?: today, today)
    fun back(from: AnalyticsPeriod): List<AnalyticsPeriod> = generateSequence(from) { it.shift(-1) }.takeWhile { it.to >= start }.toList()
    fun choices(periods: List<AnalyticsPeriod>) = periods.map { period -> MenuChoice(period.label(), period == shown) { onChoose(period) } }
    val quarter = AnalyticsPeriod.Quarter(today.year, today.month.ordinal / 3 + 1)
    val ranges = quickPeriods(today).map { (name, range) -> range.toPeriod().let { period -> MenuChoice(name, period == shown) { onChoose(period) } } }
    return listOf(
        MenuChoice("Квартал", shown is AnalyticsPeriod.Quarter, children = choices(back(quarter))),
        MenuChoice("Год", shown is AnalyticsPeriod.Year, children = choices(back(AnalyticsPeriod.Year(today.year)))),
        MenuChoice("Свой период", shown is AnalyticsPeriod.Custom, children = listOf(MenuChoice("Выбрать даты", selected = false, run = onCustom)) + ranges),
    ) + choices(back(AnalyticsPeriod.Month(today.yearMonth)))
}
