package app.moneytracker.feature.analytics.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.moneytracker.core.analytics.AnalyticsBook
import app.moneytracker.core.analytics.AnalyticsFlow
import app.moneytracker.core.analytics.AnalyticsFlowFilter
import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.analytics.FlowSelection
import app.moneytracker.core.analytics.FlowType
import app.moneytracker.core.analytics.flows
import app.moneytracker.core.designsystem.component.AmountKind
import app.moneytracker.core.designsystem.component.ListHeader
import app.moneytracker.core.designsystem.component.MtFilterChip
import app.moneytracker.core.designsystem.component.OperationAvatar
import app.moneytracker.core.designsystem.component.OperationRow
import app.moneytracker.core.designsystem.component.TagLabel
import app.moneytracker.core.designsystem.format.AmountSign
import app.moneytracker.core.designsystem.format.ruPlural
import app.moneytracker.core.designsystem.icon.MtIcons
import app.moneytracker.core.designsystem.mapping.categoryPath
import app.moneytracker.core.designsystem.mapping.tagColorOf
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationFilter
import app.moneytracker.core.model.payee.PayeeId
import app.moneytracker.core.model.repository.OperationRepository
import app.moneytracker.core.model.tag.TagId
import app.moneytracker.core.navigation.AnalyticsOpsRoute
import app.moneytracker.core.navigation.OperationEditorRoute
import app.moneytracker.feature.analytics.navigation.ReportNav
import app.moneytracker.feature.analytics.navigation.reportViewModel
import app.moneytracker.feature.analytics.state.AnalyticsRefs
import app.moneytracker.feature.analytics.state.ReportData
import app.moneytracker.feature.analytics.state.RuMonths
import app.moneytracker.feature.analytics.state.label
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.LocalDate
import kotlinx.datetime.yearMonth
import org.koin.compose.koinInject
import kotlin.math.abs
import kotlin.uuid.Uuid

/**
 * The filters of «Операции»: the route's, minus what the user has taken off. [range] — the route's own period instead
 * of the tab's; [allHistory] — the period chip is off.
 */
internal data class OpsParams(
    val categoryId: CategoryId? = null,
    val includeSubcategories: Boolean = true,
    val tagId: TagId? = null,
    val accountId: AccountId? = null,
    val payeeId: PayeeId? = null,
    val date: LocalDate? = null,
    val range: AnalyticsPeriod? = null,
    val allHistory: Boolean = false,
)

internal fun AnalyticsOpsRoute.toParams() = OpsParams(
    categoryId = categoryId?.let { CategoryId(Uuid.parse(it)) },
    includeSubcategories = includeSubcategories,
    payeeId = payeeId?.let { PayeeId(Uuid.parse(it)) },
    date = date?.let(LocalDate::parse),
    range = from?.let { start -> to?.let { end -> rangeOf(LocalDate.parse(start), LocalDate.parse(end)) } },
)

/** A whole calendar month comes back as [AnalyticsPeriod.Month], so its chip reads «Ноябрь 2026». */
internal fun rangeOf(from: LocalDate, to: LocalDate): AnalyticsPeriod {
    val month = from.yearMonth
    return if (from == month.firstDay && to == month.lastDay) AnalyticsPeriod.Month(month) else AnalyticsPeriod.Custom(from, to)
}

/** The flows behind the chips, and the top categories the selection would have without its category filter. */
internal class OpsResult(val selection: FlowSelection, val categories: List<CategoryId>)

/** The day when [OpsParams.date] is set, all history when the period chip is off, then the route range or the tab period. */
internal fun OpsParams.periodIn(book: AnalyticsBook, tabPeriod: AnalyticsPeriod): AnalyticsPeriod = when {
    date != null -> AnalyticsPeriod.Custom(date, date)
    allHistory -> AnalyticsPeriod.Custom(minOf(book.historyStart ?: book.today, book.today), book.today)
    else -> range ?: tabPeriod
}

private fun computeOps(book: AnalyticsBook, tabPeriod: AnalyticsPeriod, params: OpsParams): OpsResult {
    val filter = AnalyticsFlowFilter(
        period = params.periodIn(book, tabPeriod),
        categoryId = params.categoryId,
        includeSubcategories = params.includeSubcategories,
        tagId = params.tagId,
        accountId = params.accountId,
        payeeId = params.payeeId,
        date = params.date,
    )
    val selection = book.flows(filter)
    val categories = if (params.categoryId == null) {
        selection.flows.map { it.topCategoryId }.distinct()
    } else {
        book.flows(filter.copy(categoryId = null)).flows.map { it.topCategoryId }.distinct()
    }
    return OpsResult(selection, categories)
}

/** Transfers between two budget accounts of one day: not flows, so they come from the operations themselves. */
internal class DayTransfersViewModel(operations: OperationRepository, date: LocalDate) : ViewModel() {
    val transfers: StateFlow<List<Operation>> = operations.observeOperations(OperationFilter(from = date, to = date))
        .map { list -> list.filter { it.details is OperationDetails.Transfer } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
}

@Composable
internal fun OpsScreen(route: AnalyticsOpsRoute, nav: ReportNav) {
    val viewModel = reportViewModel("ops-$route", route.toParams(), ::computeOps)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val params by viewModel.params.collectAsStateWithLifecycle()
    val transfers = params.date?.let { date ->
        val repository = koinInject<OperationRepository>()
        val model = viewModel(key = "ops-transfers-$date") { DayTransfersViewModel(repository, date) }
        model.transfers.collectAsStateWithLifecycle().value
    }.orEmpty()
    ReportScaffold(
        title = "Операции",
        state = state,
        onBack = nav.back,
        onPeriodChange = null,
        contentPadding = PaddingValues(bottom = 16.dp),
        belowPeriod = { data -> OpsChips(data, params) { change -> viewModel.updateParams(change) } },
    ) { data ->
        val shownTransfers = if (params.date != null) dayTransfers(transfers, params, data.refs) else emptyList()
        opsList(data, params, shownTransfers, nav)
    }
}

/** Transfers that both sides keep in the budget, narrowed by the account and tag chips; none under a category. */
internal fun dayTransfers(operations: List<Operation>, params: OpsParams, refs: AnalyticsRefs): List<Operation> {
    if (params.categoryId != null || params.payeeId != null) return emptyList()
    return operations.filter { operation ->
        val details = operation.details as? OperationDetails.Transfer ?: return@filter false
        val inBudget = refs.accountsById[details.fromAccountId]?.inBudget == true && refs.accountsById[details.toAccountId]?.inBudget == true
        inBudget &&
            (params.accountId == null || params.accountId == details.fromAccountId || params.accountId == details.toAccountId) &&
            (params.tagId == null || params.tagId in operation.tagIds)
    }
}

/** «14 операций»; a calendar day — «2 расхода». */
internal fun opsSummary(count: Int, dayMode: Boolean): String =
    if (dayMode) "$count ${ruPlural(count, "расход", "расхода", "расходов")}"
    else "$count ${ruPlural(count, "операция", "операции", "операций")}"

/** A signed sum of flows as the feed writes it: expenses «−3 600 ֏», income or refunds in excess «+1 500 ֏». */
internal fun signedFlowsText(flows: List<AnalyticsFlow>, currency: CurrencyCode): String {
    var expense = 0L
    for (flow in flows) {
        expense += when (flow.type) {
            FlowType.EXPENSE -> flow.amount.amountMinor
            FlowType.REFUND, FlowType.INCOME -> -flow.amount.amountMinor
        }
    }
    val money = Money(abs(expense), currency)
    return money.text(if (expense > 0) AmountSign.Minus else if (expense < 0) AmountSign.Plus else AmountSign.None)
}

/** Flows by day, newest first, as they come. */
internal fun groupByDay(flows: List<AnalyticsFlow>): List<Pair<LocalDate, List<AnalyticsFlow>>> =
    flows.groupBy { it.date }.entries.sortedByDescending { it.key }.map { it.key to it.value }

private fun LazyListScope.opsList(data: ReportData<OpsResult>, params: OpsParams, transfers: List<Operation>, nav: ReportNav) {
    val selection = data.report.selection
    val currency = data.book.mainCurrency
    val dayMode = params.date != null
    if (selection.count == 0 && transfers.isEmpty()) {
        item(key = "empty") {
            CenteredNote("filter_alt_off", "Операций нет", "В этой выборке ничего нет. Снимите один из фильтров выше.")
        }
        return
    }
    item(key = "summary") {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(opsSummary(selection.count, dayMode), style = MoneyTrackerTheme.typography.bodyMedium, color = MoneyTrackerTheme.colors.onSurfaceVariant)
            NumberText(signedFlowsText(selection.flows, currency), style = MoneyTrackerTheme.amountTypography.medium)
        }
    }
    val day = params.date
    val days = groupByDay(selection.flows).ifEmpty { if (day != null) listOf(day to emptyList()) else emptyList() }
    days.forEach { (date, flows) ->
        item(key = "day-$date") { ListHeader(dayTitle(date, data.today), trailing = signedFlowsText(flows, currency)) }
        items(flows, key = { "op-${it.operationId.value}" }) { flow ->
            FlowRow(flow, data.refs) { nav.open(OperationEditorRoute(flow.operationId.value.toString())) }
        }
    }
    if (transfers.isNotEmpty()) {
        items(transfers, key = { "tr-${it.id.value}" }) { operation ->
            Box(Modifier.alpha(0.6f)) {
                TransferRow(operation, data.refs) { nav.open(OperationEditorRoute(operation.id.value.toString())) }
            }
        }
        item(key = "transfers-note") {
            Text(
                "Перевод между бюджетными счетами в расход не входит — показан серым для полноты. Перевод на счёт вне " +
                    "бюджета (вклад) считался бы расходом.",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MoneyTrackerTheme.typography.bodySmall,
                color = MoneyTrackerTheme.colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun FlowRow(flow: AnalyticsFlow, refs: AnalyticsRefs, onClick: () -> Unit) {
    val avatar = refs.avatar(flow.categoryId)
    val path = refs.categoryPathName(flow.categoryId)
    val refund = flow.type == FlowType.REFUND
    val foreign = flow.original.currency != flow.amount.currency
    OperationRow(
        title = if (refund) "$path · возврат" else path,
        subtitle = listOfNotNull(refs.payeeName(flow.payeeId), refs.accountName(flow.accountId), flow.comment?.takeIf { it.isNotBlank() })
            .joinToString(" · "),
        avatar = OperationAvatar.Category(avatar.icon, avatar.color),
        amount = flow.original,
        amountKind = if (flow.type == FlowType.EXPENSE) AmountKind.Expense else AmountKind.Income,
        onClick = onClick,
        secondaryAmount = flow.amount.takeIf { foreign },
        subtitleIcon = when {
            refund -> MtIcons.REFUND
            flow.recurringOperationId != null -> MtIcons.PLANNED
            else -> null
        },
        tags = flow.tagIds.mapNotNull { id -> refs.tagsById[id]?.let { TagLabel(it.name, tagColorOf(it.id)) } },
    )
}

@Composable
private fun TransferRow(operation: Operation, refs: AnalyticsRefs, onClick: () -> Unit) {
    val details = operation.details as OperationDetails.Transfer
    val from = refs.accountsById[details.fromAccountId]
    val to = refs.accountsById[details.toAccountId]
    val category = details.categoryId?.let(refs.categoriesById::get)
    val title = operation.comment?.takeIf { it.isNotBlank() }
        ?: category?.let { categoryPath(it, refs.categoriesById) }
        ?: "Перевод"
    val fromMoney = Money(details.fromAmountMinor, from?.currency ?: return)
    val toMoney = Money(details.toAmountMinor, to?.currency ?: return)
    OperationRow(
        title = title,
        subtitle = "${from.name} → ${to.name}",
        avatar = OperationAvatar.Transfer,
        amount = fromMoney,
        amountKind = AmountKind.Transfer,
        onClick = onClick,
        secondaryAmount = toMoney.takeIf { it.currency != fromMoney.currency },
        secondaryPrefix = "→",
    )
}

@Composable
private fun OpsChips(data: ReportData<OpsResult>, params: OpsParams, update: ((OpsParams) -> OpsParams) -> Unit) {
    val refs = data.refs
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val date = params.date
        when {
            date != null -> RemovableChip(RuMonths.day(date), onRemove = { update { it.copy(date = null) } })
            !params.allHistory -> RemovableChip((params.range ?: data.period).label(), onRemove = { update { it.copy(allHistory = true) } })
        }
        val category = params.categoryId
        if (category != null && date == null) {
            val name = if (params.includeSubcategories) refs.categoryName(category) else refs.categoryPathName(category)
            RemovableChip(name, avatar = refs.avatar(category), onRemove = { update { it.copy(categoryId = null, includeSubcategories = true) } })
        }
        params.payeeId?.let { payee ->
            RemovableChip(refs.payeeName(payee) ?: "Получатель", onRemove = { update { it.copy(payeeId = null) } })
        }
        val budgetAccounts = refs.accountsById.values.filter { it.inBudget && !it.archived }.sortedBy { it.name.lowercase() }
        MenuChip(
            label = refs.accountName(params.accountId) ?: "Бюджетные счета",
            selected = params.accountId != null,
            resetLabel = "Все бюджетные счета",
            items = budgetAccounts.map { it.id to it.name },
            onPick = { id -> update { it.copy(accountId = id) } },
        )
        if (date != null) {
            MenuChip(
                label = category?.let { refs.categoryName(it) } ?: "Категория",
                selected = category != null,
                resetLabel = "Все категории",
                items = data.report.categories.map { id ->
                    id to refs.categoryName(id)
                },
                onPick = { id -> update { it.copy(categoryId = id, includeSubcategories = true) } },
            )
        } else {
            MenuChip(
                label = refs.tagName(params.tagId) ?: "Метки",
                selected = params.tagId != null,
                resetLabel = "Все метки",
                items = refs.tags.filter { !it.archived }.map { it.id to it.name },
                onPick = { id -> update { it.copy(tagId = id) } },
            )
        }
    }
}

@Composable
private fun <T : Any> MenuChip(label: String, selected: Boolean, resetLabel: String, items: List<Pair<T, String>>, onPick: (T?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        MtFilterChip(label = label, selected = selected, onClick = { expanded = true }, dropdown = true, compact = true)
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text(resetLabel) }, onClick = { expanded = false; onPick(null) })
            items.forEach { (value, name) ->
                DropdownMenuItem(text = { Text(name) }, onClick = { expanded = false; onPick(value) })
            }
        }
    }
}
