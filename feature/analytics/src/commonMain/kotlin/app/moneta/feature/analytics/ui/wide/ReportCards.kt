package app.moneta.feature.analytics.ui.wide

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.AnalyticsFlow
import app.moneta.core.analytics.AnalyticsFlowFilter
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.FlowSelection
import app.moneta.core.analytics.FlowType
import app.moneta.core.analytics.flows
import app.moneta.core.analytics.report.MonthAmount
import app.moneta.core.analytics.report.PayeeShare
import app.moneta.core.analytics.report.TopKind
import app.moneta.core.analytics.report.categoryMonths
import app.moneta.core.analytics.report.payeeFlows
import app.moneta.core.analytics.report.payees
import app.moneta.core.analytics.report.recurring
import app.moneta.core.designsystem.chart.compactAmountLabel
import app.moneta.core.designsystem.component.CategoryAvatar
import app.moneta.core.designsystem.component.MtCardHeader
import app.moneta.core.designsystem.component.RowAvatar
import app.moneta.core.designsystem.component.WideButton
import app.moneta.core.designsystem.component.WideButtonStyle
import app.moneta.core.designsystem.component.denseHeight
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.format.nearAmount
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.repository.OperationRepository
import app.moneta.feature.analytics.navigation.reportViewModel
import app.moneta.feature.analytics.state.AnalyticsRefs
import app.moneta.feature.analytics.state.label
import app.moneta.feature.analytics.ui.DayTransfersViewModel
import app.moneta.feature.analytics.ui.OpsParams
import app.moneta.feature.analytics.ui.PatternContent
import app.moneta.feature.analytics.ui.dayTransfers
import app.moneta.feature.analytics.ui.makeRegularRoute
import app.moneta.feature.analytics.ui.opsSummary
import app.moneta.feature.analytics.ui.patternTitle
import app.moneta.feature.analytics.ui.payeeName
import app.moneta.feature.analytics.ui.signedFlowsText
import app.moneta.feature.analytics.ui.text
import app.moneta.feature.analytics.ui.whole
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth
import org.koin.compose.koinInject

private const val CARD_MONTHS = 6

/** The operations of a card, with what stands over them. */
internal class CardOperations(
    val period: AnalyticsPeriod,
    val selection: FlowSelection,
    /** The same by month; empty — nothing to compare. */
    val months: List<MonthAmount>,
    val payee: PayeeShare? = null,
)

internal fun categoryCard(book: AnalyticsBook, tabPeriod: AnalyticsPeriod, item: CardItem.Category): CardOperations {
    val period = item.month?.let(AnalyticsPeriod::Month) ?: tabPeriod
    val selection = book.flows(AnalyticsFlowFilter(period, categoryId = item.id, includeSubcategories = !item.ownOnly))
    val window = book.categoryMonths(windowEnd(period.lastMonth, book.today.yearMonth, CARD_MONTHS), CARD_MONTHS)
    val rows = window.rows.flatMap { listOf(it) + it.children }
    val row = if (item.ownOnly) {
        // A category that is not split has no row of its own money: its whole row is that.
        rows.firstOrNull { it.categoryId == item.id && it.isParentItself }
            ?: rows.firstOrNull { it.categoryId == item.id && it.children.isEmpty() }
    } else {
        rows.firstOrNull { it.categoryId == item.id && !it.isParentItself }
    }
    return CardOperations(period, selection, row?.cells.orEmpty())
}

internal fun payeeCard(book: AnalyticsBook, period: AnalyticsPeriod, item: CardItem.Payee): CardOperations {
    val last = windowEnd(period.lastMonth, book.today.yearMonth, CARD_MONTHS)
    val months = lastMonths(last, CARD_MONTHS).map { month ->
        val amount = book.payees(AnalyticsPeriod.Month(month), item.kind).rows.firstOrNull { it.payeeId == item.id }?.amount
        MonthAmount(month, amount ?: Money(0, book.mainCurrency), month.lastDay > book.today)
    }
    return CardOperations(
        period = period,
        selection = book.payeeFlows(period, item.kind, item.id),
        months = months,
        payee = book.payees(period, item.kind).rows.firstOrNull { it.payeeId == item.id },
    )
}

/** «5 операций в ноябре», «5 операций за IV квартал 2026». */
internal fun operationsIn(count: Int, period: AnalyticsPeriod, today: LocalDate): String = when (period) {
    is AnalyticsPeriod.Month -> "${opsSummary(count, dayMode = false)} в ${RuDates.prepositional(period.month)}" +
        if (period.month.year == today.year) "" else " ${period.month.year}"
    else -> "${opsSummary(count, dayMode = false)} за ${period.label()}"
}

@Composable
internal fun CategoryReportCard(item: CardItem.Category, actions: CardActions) {
    val viewModel = reportViewModel("card", item) { book, period, params -> categoryCard(book, period, params) }
    WideReady(viewModel) { data ->
        val card = data.report
        val refs = data.refs
        val name = refs.categoryName(item.id)
        Column(Modifier.fillMaxSize()) {
            MtCardHeader(
                if (item.ownOnly && refs.hasChildren(item.id)) "$name, без подкатегории" else name,
                actions.close,
                subtitle = refs.categoryPathName(item.id).takeIf { it != name },
            )
            OperationsList(
                flows = card.selection.flows,
                refs = refs,
                today = data.today,
                title = { flowTitle(it, refs) },
                onOpen = actions.openOperation,
                emptyText = "Операций нет",
            ) {
                CardFigure(signedFlowsText(card.selection.flows, data.book.mainCurrency), operationsIn(card.selection.count, card.period, data.today))
                MonthBars(card.months, (card.period as? AnalyticsPeriod.Month)?.month) { month ->
                    val tabMonth = (data.period as? AnalyticsPeriod.Month)?.month
                    actions.show(item.copy(month = month.takeUnless { item.ofTab && it == tabMonth }))
                }
            }
        }
    }
}

private fun AnalyticsRefs.hasChildren(id: CategoryId): Boolean = categoriesById.values.any { it.parentId == id }

@Composable
internal fun PayeeReportCard(item: CardItem.Payee, actions: CardActions) {
    val viewModel = reportViewModel("card", item) { book, period, params -> payeeCard(book, period, params) }
    WideReady(viewModel) { data ->
        val card = data.report
        Column(Modifier.fillMaxSize()) {
            MtCardHeader(payeeName(item.id, data.refs), actions.close)
            OperationsList(
                flows = card.selection.flows,
                refs = data.refs,
                today = data.today,
                title = { data.refs.categoryPathName(it.categoryId) },
                onOpen = actions.openOperation,
                emptyText = if (item.kind == TopKind.INCOMES) "Доходов за этот период нет" else "Расходов за этот период нет",
            ) {
                val refunds = card.selection.flows.count { it.type == FlowType.REFUND }
                val average = card.payee?.averageTicket?.let { ", в среднем ${nearAmount(it)}" }.orEmpty()
                CardFigure(
                    signedFlowsText(card.selection.flows, data.book.mainCurrency),
                    operationsIn(card.selection.count - refunds, card.period, data.today) + average + if (refunds > 0) ", возвратов: $refunds" else "",
                )
                MonthBars(card.months, (card.period as? AnalyticsPeriod.Month)?.month, kindColor(item.kind), onPick = null)
            }
        }
    }
}

@Composable
internal fun DayReportCard(item: CardItem.Day, actions: CardActions) {
    val repository = koinInject<OperationRepository>()
    val transfers by viewModel(key = "transfers") { DayTransfersViewModel(repository, item.date) }.transfers.collectAsStateWithLifecycle()
    val viewModel = reportViewModel("card", item) { book, _, params ->
        book.flows(AnalyticsFlowFilter(AnalyticsPeriod.Custom(params.date, params.date), date = params.date))
    }
    WideReady(viewModel) { data ->
        val flows = data.report.flows
        val shownTransfers = dayTransfers(transfers, OpsParams(date = item.date), data.refs)
        Column(Modifier.fillMaxSize()) {
            MtCardHeader(RuDates.dayFull(item.date, data.today), actions.close)
            OperationsList(
                flows = flows,
                refs = data.refs,
                today = data.today,
                title = { flowTitle(it, data.refs) },
                onOpen = actions.openOperation,
                emptyText = if (item.date > data.today) "Этот день ещё впереди" else "Расходов в этот день не было",
                withAvatar = true,
                transfers = shownTransfers,
            ) {
                CardFigure(signedFlowsText(flows, data.book.mainCurrency), opsSummary(flows.size, dayMode = false))
            }
        }
    }
}

@Composable
internal fun PatternReportCard(item: CardItem.Pattern, actions: CardActions) {
    val viewModel = reportViewModel("card", item) { book, _, params ->
        book.recurring().let { it.patterns + it.hidden }.firstOrNull { CardItem.Pattern(it) == params }
    }
    WideReady(viewModel) { data ->
        val pattern = data.report
        // The pattern is gone: its operations were edited meanwhile.
        LaunchedEffect(pattern == null) { if (pattern == null) actions.close() }
        if (pattern == null) return@WideReady
        val hidden = data.book.recurring().hidden.any { it.key == pattern.key }
        Column(Modifier.fillMaxSize()) {
            MtCardHeader(patternTitle(pattern, data.refs), actions.close)
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PatternContent(
                    pattern = pattern,
                    data = data,
                    payments = Int.MAX_VALUE,
                    onOpenOperation = actions.openOperation,
                ) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!pattern.isRegular && !hidden) {
                            WideButton("В регулярные", { actions.open(makeRegularRoute(pattern)) }, icon = "event_repeat")
                        }
                        WideButton(
                            if (hidden) "Вернуть в список" else "Не повторяется",
                            { actions.setHidden(pattern, !hidden) },
                            style = WideButtonStyle.Outlined,
                        )
                    }
                }
            }
        }
    }
}

/** The payee or what was written about it; an operation without either is named by its category. */
internal fun flowTitle(flow: AnalyticsFlow, refs: AnalyticsRefs): String =
    refs.payeeName(flow.payeeId) ?: flow.comment?.takeIf { it.isNotBlank() } ?: refs.categoryPathName(flow.categoryId)

@Composable
private fun CardFigure(amount: String, note: String) {
    Column(Modifier.padding(horizontal = 16.dp)) {
        WideFigure(amount)
        WideNote(note)
    }
}

/** The same by month: small bars, [current] is the one in the card; a click on another one shows it. */
@Composable
private fun MonthBars(
    months: List<MonthAmount>,
    current: YearMonth?,
    color: Color = MonetaTheme.extendedColors.chartExpense,
    onPick: ((YearMonth) -> Unit)?,
) {
    if (months.all { it.amount.amountMinor <= 0 }) return
    val max = months.maxOf { it.amount.amountMinor }.coerceAtLeast(1).toFloat()
    val colors = MonetaTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp).height(92.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        months.forEach { month ->
            val text = "${RuDates.monthName(month.month, month.month.year)}: ${month.amount.text()}"
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(MtShapes.xs)
                    .then(if (onPick != null) Modifier.clickable(role = Role.Button) { onPick(month.month) } else Modifier)
                    .semantics { contentDescription = text },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom,
            ) {
                Text(
                    compactAmountLabel(month.amount.whole()),
                    style = MonetaTheme.typography.labelSmall.copy(fontSize = 10.sp, letterSpacing = 0.sp),
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
                Box(
                    Modifier
                        .padding(vertical = 2.dp)
                        .fillMaxWidth()
                        .height((54 * (month.amount.amountMinor / max).coerceIn(0f, 1f)).dp.coerceAtLeast(2.dp))
                        .alpha(if (month.month == current) 1f else 0.4f)
                        .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                        .background(color),
                )
                Text(
                    RuDates.monthShort(month.month),
                    style = MonetaTheme.typography.bodySmall,
                    color = if (month.month == current) colors.onSurface else colors.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun OperationsList(
    flows: List<AnalyticsFlow>,
    refs: AnalyticsRefs,
    today: LocalDate,
    title: (AnalyticsFlow) -> String,
    onOpen: (String) -> Unit,
    emptyText: String,
    withAvatar: Boolean = false,
    transfers: List<Operation> = emptyList(),
    head: @Composable () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize()) {
        item(key = "head") { Column(Modifier.padding(bottom = 10.dp)) { head() } }
        if (flows.isEmpty() && transfers.isEmpty()) {
            item(key = "empty") { WideNote(emptyText, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
        }
        items(flows, key = { it.operationId.value.toString() }) { flow ->
            val spent = flow.type == FlowType.EXPENSE || flow.type == FlowType.SET_ASIDE
            CardOperationRow(
                date = if (withAvatar) null else shortDate(flow.date, today),
                avatar = if (withAvatar) refs.avatar(flow.categoryId) else null,
                title = if (flow.type == FlowType.REFUND) "${title(flow)} · возврат" else title(flow),
                amount = formatAmount(flow.original, if (spent) AmountSign.Minus else AmountSign.Plus),
                inMain = flow.amount.takeIf { it.currency != flow.original.currency }?.let { "≈ ${it.text()}" },
                income = !spent,
            ) { onOpen(flow.operationId.value.toString()) }
        }
        if (transfers.isNotEmpty()) {
            item(key = "transfers") {
                WideNote("Переводы между своими счетами, в расход не входят", Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp))
            }
            items(transfers, key = { "t-${it.id.value}" }) { operation ->
                val details = operation.details as OperationDetails.Transfer
                val from = refs.accountsById[details.fromAccountId] ?: return@items
                CardOperationRow(
                    date = null,
                    avatar = null,
                    title = "${from.name} → ${refs.accountName(details.toAccountId).orEmpty()}",
                    amount = formatAmount(Money(details.fromAmountMinor, from.currency), AmountSign.None),
                    inMain = null,
                    income = false,
                ) { onOpen(operation.id.value.toString()) }
            }
        }
    }
}

/** «18 ноя», «18 ноя 25» for another year. */
private fun shortDate(date: LocalDate, today: LocalDate): String =
    if (date.year == today.year) RuDates.dayMonthShort(date) else "${RuDates.dayMonthShort(date)} ${(date.year % 100).toString().padStart(2, '0')}"

@Composable
private fun CardOperationRow(
    date: String?,
    avatar: RowAvatar?,
    title: String,
    amount: String,
    inMain: String?,
    income: Boolean,
    onClick: () -> Unit,
) {
    val colors = MonetaTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = denseHeight(34.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (date != null) WideNote(date, Modifier.width(if (date.length > 7) 66.dp else 46.dp), maxLines = 1)
        if (avatar != null) CategoryAvatar(avatar.icon, avatar.color, size = 22.dp, iconSize = 14.dp)
        GridText(title, Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.End) {
            GridText(amount, color = if (income) MonetaTheme.extendedColors.amountIncome else colors.onSurface)
            if (inMain != null) WideNote(inMain, maxLines = 1)
        }
    }
}
