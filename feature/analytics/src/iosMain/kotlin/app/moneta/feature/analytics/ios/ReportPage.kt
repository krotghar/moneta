package app.moneta.feature.analytics.ios

import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.designsystem.ios.Haptics
import app.moneta.core.designsystem.ios.LinkedList
import app.moneta.core.designsystem.ios.MenuChoice
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.recurring.RecurringPatternKey
import app.moneta.feature.analytics.state.ReportData
import app.moneta.feature.analytics.state.ReportState
import app.moneta.feature.analytics.state.ReportViewModel
import app.moneta.feature.analytics.state.RuMonths
import app.moneta.feature.analytics.state.canGoNext
import app.moneta.feature.analytics.state.canGoPrevious
import app.moneta.feature.analytics.state.yearsWithData
import app.moneta.feature.analytics.ui.shiftedBy
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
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
 * One report: the shared model of the Android screen and the lines made of its data. [months] — the report is of the month of the
 * tab, its bar stands first; [onPeriod] — what another month does to the params; [title] — for a report named by its data;
 * [years] — the bar goes by years.
 */
internal class ReportPage<P, T>(
    koin: Koin,
    initial: P,
    private val navigator: IosAnalyticsNavigator,
    compute: (book: AnalyticsBook, period: AnalyticsPeriod, params: P) -> T,
    private val months: Boolean = true,
    title: ((ReportData<T>) -> String)? = null,
    private val years: (P) -> Boolean = { false },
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

    private fun setMonth(month: YearMonth) {
        Haptics.selection()
        model.setPeriod(AnalyticsPeriod.Month(month))
    }

    private fun lines(state: ReportState<T>, params: P): List<ReportItem> = when (state) {
        ReportState.Loading -> emptyList()
        ReportState.NotConfigured -> listOf(nothing())
        is ReportState.Ready -> ReportLines().apply {
            val data = state.data
            if (data.book.isEmpty) return@apply +nothing()
            if (months) +if (years(params)) yearBar(data) else periodBar(data)
            build(data, params, this@ReportPage)
        }.items
    }

    private fun nothing() = ReportItem.Empty("empty", "chart.bar.fill", "Пока нечего считать", "Добавить операцию", navigator::newOperation)

    private fun periodBar(data: ReportData<T>): ReportItem.Period {
        val shown = data.period.lastMonth
        val current = data.today.yearMonth
        val first = minOf(data.book.historyStart?.yearMonth ?: current, shown)
        val period = AnalyticsPeriod.Month(shown)
        return ReportItem.Period(
            label = monthLabel(shown, current),
            previous = { setMonth(shown.shiftedBy(-1)) }.takeIf { period.canGoPrevious(data.book.historyStart) },
            next = { setMonth(shown.shiftedBy(1)) }.takeIf { period.canGoNext(data.today) },
            choices = generateSequence(current) { it.shiftedBy(-1) }.takeWhile { it >= first }
                .map { month -> MenuChoice("${RuMonths.nominative(month)} ${month.year}", month == shown) { setMonth(month) } }.toList(),
        )
    }

    /** The year of the month of the tab: another one keeps the month, inside the history. */
    private fun yearBar(data: ReportData<T>): ReportItem.Period {
        val shown = data.period.lastMonth
        val current = data.today.yearMonth
        val years = data.book.yearsWithData()
        val first = data.book.historyStart?.yearMonth ?: current
        fun go(year: Int) = { setMonth(YearMonth(year, shown.month).coerceIn(first, current)) }
        return ReportItem.Period(
            label = "${shown.year}",
            previous = go(shown.year - 1).takeIf { shown.year - 1 in years },
            next = go(shown.year + 1).takeIf { shown.year + 1 in years },
            choices = years.reversed().map { year -> MenuChoice("$year", year == shown.year, run = go(year)) },
            unit = "год",
        )
    }

    override val controller: UIViewController = content {
        val state by model.state.collectAsState()
        val params by model.params.collectAsState()
        val lines = remember(state, params) { lines(state, params) }
        CompositionLocalProvider(LocalScrollLink provides link) {
            LinkedList(link, lines) {
                items(lines, key = { it.key }, contentType = { it::class }) { ReportItemView(it) }
            }
        }
    }
}

/** «Декабрь», «Декабрь 2025» when it is not the year of [current]. */
internal fun monthLabel(month: YearMonth, current: YearMonth): String =
    RuMonths.nominative(month) + if (month.year == current.year) "" else " ${month.year}"
