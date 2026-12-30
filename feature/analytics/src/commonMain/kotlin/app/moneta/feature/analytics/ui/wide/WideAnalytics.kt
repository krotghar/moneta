package app.moneta.feature.analytics.ui.wide

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.report.RecurringPattern
import app.moneta.core.designsystem.component.LocalLeaveGuard
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.core.designsystem.component.MtAnchoredMenu
import app.moneta.core.designsystem.component.MtCardLayout
import app.moneta.core.designsystem.component.MtFilterChip
import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.core.designsystem.component.MtShortcut
import app.moneta.core.designsystem.component.MtShortcuts
import app.moneta.core.designsystem.component.MtSkeleton
import app.moneta.core.designsystem.component.PeriodSheet
import app.moneta.core.designsystem.component.SkeletonKind
import app.moneta.core.designsystem.component.WideButton
import app.moneta.core.designsystem.component.WideIconButton
import app.moneta.core.designsystem.component.WideLayoutMinWidth
import app.moneta.core.designsystem.component.menuAnchor
import app.moneta.core.designsystem.component.rememberMtCardState
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.navigation.OperationEditorRoute
import app.moneta.core.navigation.Route
import app.moneta.feature.analytics.navigation.ReportNav
import app.moneta.feature.analytics.navigation.reportViewModel
import app.moneta.feature.analytics.state.AnalyticsSession
import app.moneta.feature.analytics.state.ReportData
import app.moneta.feature.analytics.state.ReportState
import app.moneta.feature.analytics.state.canGoNext
import app.moneta.feature.analytics.state.canGoPrevious
import app.moneta.feature.analytics.state.label
import app.moneta.feature.analytics.state.toPeriod
import app.moneta.feature.analytics.state.toPick
import app.moneta.feature.analytics.state.yearsWithData
import app.moneta.feature.analytics.ui.patternTitle
import org.koin.compose.getKoin
import org.koin.compose.koinInject

/** What a card can do. */
internal class CardActions(
    val close: () -> Unit,
    val show: (CardItem) -> Unit,
    val openOperation: (String) -> Unit,
    val open: (Route) -> Unit,
    val setHidden: (RecurringPattern, Boolean) -> Unit,
)

/** What a report can do; [shown] is in the card. */
internal class WideHost(
    val shown: CardItem?,
    val show: (CardItem) -> Unit,
    val openReport: (WideReport) -> Unit,
    val setPeriod: (AnalyticsPeriod) -> Unit,
    val openOperation: (String) -> Unit,
    val open: (Route) -> Unit,
    val edits: WideEdits,
    val setHidden: (RecurringPattern, Boolean) -> Unit,
)

internal enum class AnalyticsKey { PreviousPeriod, NextPeriod, PreviousReport, NextReport }

/** «[» and «]» — the month, with Shift — the report. */
internal fun analyticsKey(shortcut: MtShortcut): AnalyticsKey? = when {
    shortcut.command -> null
    shortcut.key == Key.LeftBracket -> if (shortcut.shift) AnalyticsKey.PreviousReport else AnalyticsKey.PreviousPeriod
    shortcut.key == Key.RightBracket -> if (shortcut.shift) AnalyticsKey.NextReport else AnalyticsKey.NextPeriod
    else -> null
}

/** The analytics of a wide window: tabs of reports, and the operations behind any figure in the card at the right. */
@Composable
internal fun WideAnalytics(nav: ReportNav, initial: WideReport = WideReport.Overview, initialCard: CardItem? = null) {
    val model = viewModel(key = "wide-analytics") { WideAnalyticsModel(initial, initialCard) }
    val session = koinInject<AnalyticsSession>()
    val koin = getKoin()
    val edits = remember(model) { WideEdits(session, koin.getOrNull(), model.viewModelScope) }
    val card = rememberMtCardState(model.card)
    val guard = LocalLeaveGuard.current
    val frame = reportViewModel("wide-frame", Unit) { book, _, _ -> book.isEmpty }
    val state by frame.state.collectAsStateWithLifecycle()
    val ready = (state as? ReportState.Ready)?.data
    val report = model.report.value

    fun openReport(next: WideReport) {
        if (next == report) return
        val move = {
            card.replace(null)
            model.report.value = next
        }
        // A form with something typed in the card asks first.
        if (guard == null) move() else guard.leave(move)
    }
    fun openOperation(id: String) {
        if (nav.operationForm == null) {
            nav.open(OperationEditorRoute(id))
            return
        }
        val now = card.shown
        // From one form to another the way back stays to what the first was opened from.
        card.show(CardItem.Operation(id, if (now is CardItem.Operation) now.from else now))
    }
    fun setHidden(pattern: RecurringPattern, hidden: Boolean) {
        val name = ready?.let { patternTitle(pattern, it.refs) } ?: "платёж"
        edits.setHidden(pattern.key, name, hidden)
    }

    MtShortcuts { shortcut ->
        val key = analyticsKey(shortcut) ?: return@MtShortcuts false
        val data = ready ?: return@MtShortcuts true
        when (key) {
            AnalyticsKey.PreviousReport -> openReport(report.next(-1))
            AnalyticsKey.NextReport -> openReport(report.next(1))
            AnalyticsKey.PreviousPeriod -> if (report.byPeriod && data.period.canGoPrevious(data.book.historyStart)) frame.setPeriod(data.period.shift(-1))
            AnalyticsKey.NextPeriod -> if (report.byPeriod && data.period.canGoNext(data.today)) frame.setPeriod(data.period.shift(1))
        }
        true
    }

    val window = LocalWindowLayout.current
    val shown = card.shown
    // With nothing chosen the report takes the place of the card, as on the mockup: the layout is told that the card would
    // lie over it, and the report itself is given the real window back.
    val cardWindow = if (shown == null) window.copy(width = WideLayoutMinWidth) else window
    CompositionLocalProvider(LocalWindowLayout provides cardWindow) {
        MtCardLayout(
            state = card,
            modifier = Modifier.background(MonetaTheme.colors.surface),
            minCardWidth = if (shown is CardItem.Operation) OperationFormWidth else 0.dp,
            main = {
                CompositionLocalProvider(LocalWindowLayout provides window) {
                    Column(Modifier.fillMaxSize()) {
                        WideHeader(report, ready, ::openReport, frame::setPeriod)
                        when (val now = state) {
                            ReportState.Loading -> MtSkeleton(SkeletonKind.Charts)
                            ReportState.NotConfigured -> WideEmpty(
                                "currency_exchange",
                                "Не выбрана основная валюта",
                                "Отчёты считаются в ней, как и бюджет. Выберите её в разделе «Бюджет».",
                            )
                            is ReportState.Ready -> if (now.data.report && report !in ReportsOfBalances) {
                                WideEmpty("bar_chart", "Пока нечего показать", "Отчёты появятся после первых операций, сравнение с прошлым месяцем — через месяц.") {
                                    WideButton("Новая операция", { nav.open(OperationEditorRoute()) }, icon = "add")
                                }
                            } else {
                                val host = WideHost(
                                    shown, card::show, ::openReport, frame::setPeriod, ::openOperation, nav.open, edits, ::setHidden,
                                )
                                WideReportBody(report, host)
                            }
                        }
                    }
                }
            },
            card = { item ->
                val actions = CardActions(card::close, card::show, ::openOperation, nav.open, ::setHidden)
                when (item) {
                    is CardItem.Category -> CategoryReportCard(item, actions)
                    is CardItem.Payee -> PayeeReportCard(item, actions)
                    is CardItem.Day -> DayReportCard(item, actions)
                    is CardItem.Pattern -> PatternReportCard(item, actions)
                    is CardItem.Operation -> nav.operationForm?.invoke(item.id) { item.from?.let(card::show) ?: card.close() }
                }
            },
        )
    }
}

/** They have something to show before the first operation: accounts have start balances. */
private val ReportsOfBalances = setOf(WideReport.Capital, WideReport.Reserve)

/** The entry form is made for a phone. */
private val OperationFormWidth = 360.dp

@Composable
private fun WideReportBody(report: WideReport, host: WideHost) = when (report) {
    WideReport.Overview -> OverviewReport(host)
    WideReport.Categories -> CategoryMonthsTable(host)
    WideReport.IncomeExpense -> IncomeExpenseTable(host)
    WideReport.Payees -> PayeesTable(host)
    WideReport.Capital -> CapitalTable(host)
    WideReport.Calendar -> CalendarMonthGrid(host)
    WideReport.Review -> ReviewCards(host)
    WideReport.Compare -> CompareTable(host)
    WideReport.Trends -> TrendsTable(host)
    WideReport.PlanFact -> PlanFactTable(host)
    WideReport.Recurring -> RecurringTable(host)
    WideReport.Top -> TopTable(host)
    WideReport.Reserve -> ReserveReportCards(host)
    WideReport.AgeOfMoney -> AgeOfMoneyCards(host)
}

/** Narrower than this, beside an open card or form, the tabs are drawn closer to each other. */
private val TabsInFull = 800.dp

/** «Аналитика», the period with its arrows where the report has one, the tabs and «Ещё отчёты». */
@Composable
private fun WideHeader(
    report: WideReport,
    data: ReportData<Boolean>?,
    onReport: (WideReport) -> Unit,
    onPeriod: (AnalyticsPeriod) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().height(56.dp).padding(start = WideSide, end = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Аналитика", Modifier.padding(end = 10.dp), style = MonetaTheme.typography.headlineSmall, color = MonetaTheme.colors.onSurface, maxLines = 1)
        if (data != null && report.byPeriod) PeriodStepper(data, onPeriod)
    }
    if (data == null) return
    val tabs = WideReport.entries.filter { it.isTab }
    var anchor by remember { mutableStateOf(Rect.Zero) }
    var menu by remember { mutableStateOf(false) }
    BoxWithConstraints {
        val tight = maxWidth < TabsInFull
        Row(
            Modifier.fillMaxWidth().padding(start = WideSide, end = 12.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WideTabs(tabs.map { it.title }, tabs.indexOf(report).takeIf { it >= 0 }, { onReport(tabs[it]) }, Modifier.weight(1f, fill = false), tight)
            Box(Modifier.menuAnchor { anchor = it }) {
                MtFilterChip(if (report.isTab) "Ещё отчёты" else report.title, selected = !report.isTab, onClick = { menu = true }, dropdown = true)
            }
        }
    }
    if (menu) {
        MtAnchoredMenu(
            anchor,
            WideReport.entries.filter { !it.isTab }.map { more ->
                MtMenuEntry.Item(more.title, icon = more.icon, selected = more == report) { onReport(more) }
            },
            onDismiss = { menu = false },
        )
    }
}

@Composable
private fun PeriodStepper(data: ReportData<Boolean>, onPeriod: (AnalyticsPeriod) -> Unit) {
    var sheet by rememberSaveable { mutableStateOf(false) }
    val period = data.period
    val back = period.canGoPrevious(data.book.historyStart)
    val forward = period.canGoNext(data.today)
    WideIconButton("chevron_left", "Раньше", { if (back) onPeriod(period.shift(-1)) }, Modifier.alpha(if (back) 1f else DISABLED))
    Text(
        period.label(),
        Modifier.clip(MtShapes.sm).clickable(role = Role.Button) { sheet = true }.widthIn(min = 128.dp).padding(horizontal = 6.dp, vertical = 5.dp),
        style = MonetaTheme.typography.titleSmall,
        color = MonetaTheme.colors.onSurface,
        textAlign = TextAlign.Center,
        maxLines = 1,
    )
    WideIconButton("chevron_right", "Позже", { if (forward) onPeriod(period.shift(1)) }, Modifier.alpha(if (forward) 1f else DISABLED))
    if (sheet) {
        PeriodSheet(
            initial = period.toPick(),
            today = data.today,
            years = data.book.yearsWithData(),
            onApply = { pick ->
                sheet = false
                onPeriod(pick.toPeriod())
            },
            onDismiss = { sheet = false },
        )
    }
}

private const val DISABLED = 0.38f
