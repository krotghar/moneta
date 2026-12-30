package app.moneta.feature.analytics.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.FlowSelection
import app.moneta.core.analytics.report.PayeeShare
import app.moneta.core.analytics.report.PayeesReport
import app.moneta.core.analytics.report.TopKind
import app.moneta.core.analytics.report.payeeFlows
import app.moneta.core.analytics.report.payees
import app.moneta.core.designsystem.component.CategoryAvatar
import app.moneta.core.designsystem.component.DeltaLabel
import app.moneta.core.designsystem.component.ListHeader
import app.moneta.core.designsystem.component.MtSegmentedButton
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.nearAmount
import app.moneta.core.designsystem.format.ruPlural
import app.moneta.core.designsystem.text.ReportName
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.navigation.OperationEditorRoute
import app.moneta.feature.analytics.navigation.ReportNav
import app.moneta.feature.analytics.navigation.reportViewModel
import app.moneta.feature.analytics.state.AnalyticsRefs
import app.moneta.feature.analytics.state.ReportData
import app.moneta.feature.analytics.state.ReportState
import app.moneta.feature.analytics.state.label

/** The picked row: [payeeId] null — «Без получателя». */
internal data class PayeePick(val payeeId: PayeeId?)

/** The kind of the report and the row picked under the list in [pickedIn]. */
internal data class PayeesParams(
    val kind: TopKind = TopKind.EXPENSES,
    val pick: PayeePick? = null,
    val pickedIn: AnalyticsPeriod? = null,
) {
    fun pickIn(period: AnalyticsPeriod): PayeePick? = pick?.takeIf { pickedIn == period }

    /** Another period drops the pick, so coming back to [pickedIn] shows the whole list again. */
    fun forPeriod(period: AnalyticsPeriod): PayeesParams =
        if (pickedIn != null && pickedIn != period) copy(pick = null, pickedIn = null) else this

    /** A tap on a row: picks it, or drops the pick when the row is already picked. */
    fun toggle(payee: PayeeId?, period: AnalyticsPeriod): PayeesParams =
        if (pickIn(period) == PayeePick(payee)) copy(pick = null, pickedIn = null) else copy(pick = PayeePick(payee), pickedIn = period)

    fun withoutPick(): PayeesParams = copy(pick = null, pickedIn = null)

    /** Another tab (expenses / incomes) has other rows: the pick goes. */
    fun withKind(kind: TopKind): PayeesParams = copy(kind = kind, pick = null, pickedIn = null)
}

/** The report and the operations of the picked row; [ops] is not computed while nothing is picked. */
internal class PayeesData(
    val report: PayeesReport,
    val ops: FlowSelection?,
    val pick: PayeePick?,
    /** The params hold a pick of this period, but its row is not in the report (any more). */
    val pickGone: Boolean,
)

internal fun payeesData(book: AnalyticsBook, period: AnalyticsPeriod, params: PayeesParams): PayeesData {
    val report = book.payees(period, params.kind)
    // The row may be gone (its operations were edited meanwhile): then there is nothing to pick.
    val wanted = params.pickIn(period)
    val pick = wanted?.takeIf { picked -> report.rows.any { it.payeeId == picked.payeeId } }
    return PayeesData(
        report = report,
        ops = pick?.let { book.payeeFlows(period, params.kind, it.payeeId) },
        pick = pick,
        pickGone = wanted != null && pick == null,
    )
}

internal const val NO_PAYEE_NAME = "Без получателя"
internal const val DELETED_PAYEE_NAME = "Получатель удалён"

internal fun payeeName(id: PayeeId?, refs: AnalyticsRefs): String =
    if (id == null) NO_PAYEE_NAME else refs.payeeName(id) ?: DELETED_PAYEE_NAME

/** «5 операций · в среднем 4 500 ֏»; without an average ticket — «5 операций»; only refunds — «только возвраты». */
internal fun payeeRowSubtitle(row: PayeeShare): String =
    if (row.operationCount == 0) {
        "только возвраты"
    } else {
        listOfNotNull(operationsCount(row.operationCount), row.averageTicket?.let { "в среднем ${nearAmount(it)}" }).joinToString(" · ")
    }

/** «Получатель указан у 12 операций из 40». */
internal fun payeesCoverageText(report: PayeesReport): String {
    val n = report.operationsWithPayee
    return "Получатель указан у $n ${ruPlural(n, "операции", "операций", "операций")} из ${report.operationCount}"
}

@Composable
internal fun PayeesScreen(nav: ReportNav) {
    val viewModel = reportViewModel("payees", PayeesParams()) { book, period, params -> payeesData(book, period, params) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val params by viewModel.params.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val ready = state as? ReportState.Ready
    val period = ready?.data?.period
    LaunchedEffect(period) {
        if (period != null) viewModel.updateParams { it.forPeriod(period) }
    }
    val pickGone = ready?.data?.report?.pickGone == true
    LaunchedEffect(pickGone) {
        if (pickGone) viewModel.updateParams { it.withoutPick() }
    }
    // Scrolls to the operations once per new pick, from the computed data: coming back from the editor keeps the position.
    val readyPick = ready?.data?.report?.pick
    val opsHeadIndex = ready?.data?.report?.report?.rows?.size?.plus(1)
    var scrolledFor by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(ready != null, readyPick) {
        if (ready == null) return@LaunchedEffect
        val key = readyPick?.let { "payee-${it.payeeId?.value}" }
        val scroll = key != null && key != scrolledFor && opsHeadIndex != null
        // The marker goes first: an interrupted animation must not scroll again after the return from the editor.
        scrolledFor = key
        if (scroll) listState.animateScrollToItem(opsHeadIndex)
    }
    ReportScaffold(
        title = ReportName.Payees.title,
        state = state,
        onBack = nav.back,
        onPeriodChange = viewModel::setPeriod,
        listState = listState,
        contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp),
        belowPeriod = {
            MtSegmentedButton(
                options = listOf("Расходы", "Доходы"),
                selectedIndex = params.kind.ordinal,
                onSelect = { index -> viewModel.updateParams { it.withKind(TopKind.entries[index]) } },
                showCheck = false,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
            )
        },
    ) { data ->
        val report = data.report.report
        if (report.rows.isEmpty()) {
            item(key = "empty") {
                val incomes = params.kind == TopKind.INCOMES
                CenteredNote(
                    icon = "storefront",
                    title = if (incomes) "Доходов за период нет" else "Расходов за период нет",
                    text = "Здесь появятся получатели операций периода.",
                )
            }
            return@ReportScaffold
        }
        item(key = "coverage") {
            NumberText(
                payeesCoverageText(report),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
                style = MonetaTheme.typography.bodySmall,
                color = MonetaTheme.colors.onSurfaceVariant,
            )
        }
        items(report.rows, key = { "payee-${it.payeeId?.value}" }) { row ->
            PayeeRow(row, data, picked = data.report.pick == PayeePick(row.payeeId)) {
                viewModel.updateParams { it.toggle(row.payeeId, data.period) }
            }
        }
        if (data.report.pick != null) {
            val periodName = (data.period as? AnalyticsPeriod.Month)?.let { RuDates.nominative(it.month) } ?: data.period.label()
            payeeOps(data, periodName, onRemovePick = { viewModel.updateParams { it.withoutPick() } }, nav = nav)
        }
    }
}

@Composable
private fun PayeeRow(row: PayeeShare, data: ReportData<PayeesData>, picked: Boolean, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    val typography = MonetaTheme.typography
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .clip(MtShapes.md)
            .background(if (picked) colors.surfaceContainerLow else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.selected = picked }
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryAvatar(if (row.payeeId == null) "help" else "storefront", CategoryColor.Graphite, size = 36.dp, iconSize = 20.dp)
        Column(Modifier.weight(1f)) {
            Text(
                payeeName(row.payeeId, data.refs),
                style = typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            NumberText(payeeRowSubtitle(row), style = typography.bodySmall, color = colors.onSurfaceVariant)
        }
        Column(horizontalAlignment = Alignment.End) {
            NumberText(row.amount.text(), style = MonetaTheme.amountTypography.small.copy(fontSize = 15.sp), color = colors.onSurface)
            row.delta?.let { DeltaLabel(it.toDeltaValue()) }
        }
    }
}

/** «Операции · ноябрь» and the operations of the picked row by day, as in the feed; a tap opens the editor. */
private fun LazyListScope.payeeOps(data: ReportData<PayeesData>, periodName: String, onRemovePick: () -> Unit, nav: ReportNav) {
    val selection = data.report.ops ?: return
    val pick = data.report.pick ?: return
    val currency = data.book.mainCurrency
    item(key = "ops-head") {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Операции · $periodName", style = MonetaTheme.typography.titleSmall, color = MonetaTheme.colors.onSurface)
            NumberText(signedFlowsText(selection.flows, currency), style = MonetaTheme.typography.titleSmall)
        }
    }
    item(key = "ops-meta") {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RemovableChip(payeeName(pick.payeeId, data.refs), onRemove = onRemovePick)
            Text(opsSummary(selection.count, dayMode = false), style = MonetaTheme.typography.bodyMedium, color = MonetaTheme.colors.onSurfaceVariant)
        }
    }
    groupByDay(selection.flows).forEach { (date, flows) ->
        item(key = "day-$date") { ListHeader(RuDates.dayHeader(date, data.today), trailing = signedFlowsText(flows, currency)) }
        items(flows, key = { "op-${it.operationId.value}" }) { flow ->
            FlowRow(flow, data.refs, title = data.refs.categoryPathName(flow.categoryId)) {
                nav.open(OperationEditorRoute(flow.operationId.value.toString()))
            }
        }
    }
}
