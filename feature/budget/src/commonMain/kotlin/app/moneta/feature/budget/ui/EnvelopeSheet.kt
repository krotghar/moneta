package app.moneta.feature.budget.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.moneta.core.budget.BreakdownLine
import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.BreakdownAlert
import app.moneta.core.designsystem.component.BreakdownSheet
import app.moneta.core.designsystem.component.BreakdownSum
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.CategoryAvatar
import app.moneta.core.designsystem.component.ListHeader
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtSegmentedButton
import app.moneta.core.designsystem.component.OperationAvatar
import app.moneta.core.designsystem.component.OperationRow
import app.moneta.core.designsystem.component.PlannedOperationRow
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.feature.budget.state.AllocateEditor
import app.moneta.feature.budget.state.BudgetUiState
import app.moneta.feature.budget.state.EnvelopeRole
import app.moneta.feature.budget.state.EnvelopeUi
import app.moneta.feature.budget.state.SpendingWindow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minusMonth
import kotlinx.datetime.plusMonth
import app.moneta.core.designsystem.component.BreakdownLine as BreakdownRow

private const val LOAD_AHEAD_ITEMS = 20

/**
 * Breakdown of one envelope: «Доступно», «Распределено» and «Расход» tabs. [onEdit] opens the amount edit, with the
 * amount to start from (null — as allocated); [onRelease] returns the remainder of an archived envelope to «Свободные»; without it the sheet has no actions (in «Распределить» the row edits); without [onPostRecurring] the expected lines are not clickable.
 */
@Composable
internal fun EnvelopeSheet(
    state: BudgetUiState.Ready,
    categoryId: CategoryId,
    onEdit: ((Money?) -> Unit)?,
    onPostRecurring: ((RecurringOperationId, LocalDate) -> Unit)? = null,
    onRelease: (() -> Unit)? = null,
    onOpen: ((CategoryId) -> Unit)? = null,
    onMove: ((Money?) -> Unit)? = null,
) {
    val group = state.groups.firstOrNull { it.categoryId == categoryId && it.hasSubcategories }
    if (group != null) {
        GroupSheet(state, group, onEdit, onOpenChild = { onOpen?.invoke(it) }, onPostRecurring = onPostRecurring, onRelease = onRelease, onMove = onMove)
        return
    }
    val envelope = state.envelopes.firstOrNull { it.categoryId == categoryId }
    var tab by remember { mutableIntStateOf(0) }
    val scroll = rememberScrollState()
    // «Расход» scrolls its own lazy list (it can be long); the other tabs scroll the whole sheet.
    BreakdownSheet(if (tab == 2) Modifier else Modifier.verticalScroll(scroll)) {
        if (envelope == null) {
            Text(
                "В этом месяце у категории нет конверта",
                style = MonetaTheme.typography.bodyMedium,
                color = MonetaTheme.colors.onSurfaceVariant,
                modifier = Modifier.padding(Spacing.space4),
            )
            return@BreakdownSheet
        }
        SheetTitle(envelope, state)
        MtSegmentedButton(
            options = listOf("Доступно", "Распределено", "Расход"),
            selectedIndex = tab,
            onSelect = { tab = it },
            modifier = Modifier.padding(start = Spacing.space4, end = Spacing.space4, bottom = Spacing.space3),
        )
        when (tab) {
            0 -> AvailableTab(envelope, state, onShowAllocated = { tab = 1 }, onShowSpent = { tab = 2 }, onEdit = onEdit, onPostRecurring = onPostRecurring, onOpen = onOpen, onMove = onMove)
            1 -> AllocatedTab(envelope, state, onEdit)
            else -> SpentTab(envelope, state)
        }
        if (envelope.archived && onRelease != null && state.canEdit && (envelope.available?.total?.amountMinor ?: 0L) > 0L) {
            Row(Modifier.padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space4)) {
                MtButton("Вернуть остаток в Свободные", onRelease, variant = ButtonVariant.Outlined, icon = "undo")
            }
        }
    }
}

@Composable
private fun SheetTitle(envelope: EnvelopeUi, state: BudgetUiState.Ready) {
    Row(
        Modifier.fillMaxWidth().padding(start = Spacing.space4, end = Spacing.space4, bottom = Spacing.space3),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryAvatar(envelope.visual.icon, envelope.visual.color, size = 32.dp, iconSize = 18.dp)
        Column(Modifier.weight(1f)) {
            Text(
                "${envelope.name} · ${RuDates.nominative(state.month)}",
                style = MonetaTheme.typography.titleMedium,
                color = MonetaTheme.colors.onSurface,
            )
            if (envelope.role == EnvelopeRole.Child && envelope.groupName != null) {
                Text(
                    "в группе «${envelope.groupName}»",
                    style = MonetaTheme.typography.bodySmall,
                    color = MonetaTheme.colors.onSurfaceVariant,
                )
            }
        }
        val available = envelope.available?.total
        if (available != null) {
            val extended = MonetaTheme.extendedColors
            Text(
                withCurrencyGlyphs(formatAmount(available, AmountSign.Auto)),
                style = MonetaTheme.amountTypography.medium.copy(fontWeight = FontWeight.SemiBold),
                color = when {
                    available.amountMinor > 0 -> extended.budgetOk
                    available.amountMinor < 0 -> extended.budgetOver
                    else -> MonetaTheme.colors.onSurfaceVariant
                },
                softWrap = false,
                maxLines = 1,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AvailableTab(
    envelope: EnvelopeUi,
    state: BudgetUiState.Ready,
    onShowAllocated: () -> Unit,
    onShowSpent: () -> Unit,
    onEdit: ((Money?) -> Unit)?,
    onPostRecurring: ((RecurringOperationId, LocalDate) -> Unit)?,
    onOpen: ((CategoryId) -> Unit)?,
    onMove: ((Money?) -> Unit)?,
) {
    val main = state.mainCurrency
    val spending = envelope.activity.lines.filter { it.amount.amountMinor < 0 }
    val refunds = envelope.activity.lines.filterIsInstance<BreakdownLine.OperationLine>().filter { it.amount.amountMinor > 0 }
    val available = envelope.available
    val total = available?.total ?: (envelope.allocated.total + envelope.activity.total)
    BreakdownTotal(total)

    val carry = envelope.carryover
    if (carry != null) {
        val previous = state.month.minusMonth()
        val overspent = overspendingOf(state, envelope.categoryId)
        BreakdownRow(
            icon = "history",
            title = "Перенос с ${RuDates.genitive(previous)}",
            amount = carry.total,
            caption = overspent?.let {
                "перерасход ${RuDates.genitive(previous)} (${formatAmount(it.amount, AmountSign.None)}) списан из Свободных ${RuDates.genitive(state.month)}"
            },
        )
    }
    BreakdownRow(
        icon = "input",
        title = "Распределено в ${RuDates.nominative(state.month)}",
        amount = envelope.allocated.total,
        onClick = onShowAllocated,
    )
    BreakdownRow(
        icon = "receipt_long",
        title = "Расход",
        amount = spending.map { it.amount }.sum(main),
        caption = RuDates.plural(spending.size, "операция", "операции", "операций"),
        onClick = onShowSpent,
    )
    if (refunds.isNotEmpty()) {
        val first = refunds.first()
        val more = if (refunds.size > 1) " и ещё ${refunds.size - 1}" else ""
        BreakdownRow(
            icon = MtIcons.REFUND,
            title = "Возвраты",
            amount = refunds.map { it.amount }.sum(main),
            caption = "${operationTitle(first, state.names, incoming = true, refund = true)}, ${RuDates.shortDate(first.date)}$more · вернули в конверт",
            amountColor = MonetaTheme.extendedColors.amountIncome,
        )
    }
    val covered = envelope.covered?.total?.takeIf { envelope.role == EnvelopeRole.Child && it.amountMinor > 0 }
    if (covered != null && envelope.parentId != null) {
        val reserve = envelope.groupReserve
        BreakdownRow(
            icon = "shield",
            title = "Покрыто родителем «${envelope.groupName.orEmpty()}»",
            amount = covered,
            caption = if (reserve != null && reserve.amountMinor > 0) {
                "сам, по перерасходу · у родителя осталось ${formatAmount(reserve, AmountSign.None)}"
            } else {
                "всё, что было у родителя"
            },
            amountColor = MonetaTheme.extendedColors.amountIncome,
            onClick = onOpen?.let { open -> { open(envelope.parentId) } },
        )
    }
    BreakdownSum(
        label = if (available != null) "Доступно" else "Осталось по плану",
        amount = total,
        color = if (total.amountMinor < 0) MonetaTheme.extendedColors.budgetOver else Color.Unspecified,
    )

    val expected = envelope.expected
    val expectedLines = expected?.lines?.filterIsInstance<BreakdownLine.ExpectedRecurringLine>().orEmpty()
    if (expected != null && expectedLines.isNotEmpty()) {
        ExpectedRecurringBlock(envelope, expected.total, expectedLines, state, onPostRecurring)
    }

    if (!state.canEdit) return
    if (total.amountMinor < 0) {
        BreakdownAlert(overspentWarning(envelope, state), modifier = Modifier.padding(top = Spacing.space4))
    } else if (covered != null) {
        InfoPlate(
            "Перерасход подкатегории сначала покрывается из своих денег родителя. Плюсы соседних подкатегорий не трогаются.",
            modifier = Modifier.padding(top = Spacing.space4),
        )
    }
    if (onEdit == null) return
    FlowRow(
        Modifier.fillMaxWidth().padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space4),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
        verticalArrangement = Arrangement.spacedBy(Spacing.space2),
    ) {
        if (total.amountMinor < 0) {
            MtButton(
                "Покрыть из Свободных · ${AllocateEditor.plain(-total)}",
                { onEdit(envelope.allocated.total - total) },
                icon = "input",
            )
            onMove?.let { CoverFromEnvelopeButton { it(-total) } }
        }
        EditAmountButton(onEdit)
        if (total.amountMinor >= 0 && !envelope.archived) onMove?.let { MoveButton { it(null) } }
    }
}

/** What happens to the minus of an overspent [envelope] if it is not covered. */
internal fun overspentWarning(envelope: EnvelopeUi, state: BudgetUiState.Ready): String {
    val total = envelope.available?.total ?: (envelope.allocated.total + envelope.activity.total)
    val covered = envelope.covered?.total?.takeIf { envelope.role == EnvelopeRole.Child && it.amountMinor > 0 }
    val nextMonth = state.month.plusMonth()
    val prefix = if (covered != null) "Родитель отдал всё, что было. " else ""
    val tail = if (covered != null) {
        ", а конверт начнёт ${RuDates.nominative(nextMonth)} с нуля."
    } else {
        " отдельной строкой, а конверт начнёт ${RuDates.nominative(nextMonth)} с нуля."
    }
    return prefix + "Если не покрыть до конца ${RuDates.genitive(state.month)}, ${formatAmount(-total, AmountSign.None)} спишутся " +
        "из Свободных ${RuDates.genitive(nextMonth)}$tail"
}

/** «Ожидается в декабре · 2 ≈ 2 750 ֏»: awaited occurrences of recurring rules, for reference only. */
@Composable
internal fun ExpectedRecurringBlock(
    envelope: EnvelopeUi,
    total: Money,
    lines: List<BreakdownLine.ExpectedRecurringLine>,
    state: BudgetUiState.Ready,
    onPost: ((RecurringOperationId, LocalDate) -> Unit)?,
) {
    ListHeader(
        title = "Ожидается в ${RuDates.prepositional(state.month)} · ${lines.size}",
        trailing = expectedBlockTotal(total),
        planned = true,
        modifier = Modifier.padding(top = Spacing.space2),
    )
    lines.forEach { line ->
        val accountId = state.names.recurring[line.recurringOperationId]?.accountId
        PlannedOperationRow(
            title = envelope.name,
            subtitle = accountId?.let(state.names.accounts::get).orEmpty(),
            icon = envelope.visual.icon,
            badge = RuDates.shortDate(line.date),
            amount = line.original,
            onClick = onPost?.let { post ->
                { post(line.recurringOperationId, line.date) }
            },
            onSkip = null,
            onPost = null,
            secondaryAmount = line.amount.takeIf { line.original.currency != it.currency },
        )
    }
    val colors = MonetaTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space3)
            .clip(MtShapes.md)
            .background(MonetaTheme.extendedColors.plannedContainer)
            .padding(Spacing.space3),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
    ) {
        MtIcon("info", size = 18.dp, tint = colors.onSurface)
        Text(
            "Справочно: ожидаемые не вычитаются из «Доступно», пока вы их не проведёте. Хватает ли — решаете сами.",
            style = MonetaTheme.typography.bodySmall,
            color = colors.onSurface,
        )
    }
}

@Composable
private fun EditAmountButton(onEdit: (Money?) -> Unit) {
    MtButton("Изменить сумму", { onEdit(null) }, variant = ButtonVariant.Outlined, icon = "edit")
}

/** Opens the move sheet with this envelope as the receiver of its overspending. */
@Composable
internal fun CoverFromEnvelopeButton(onClick: () -> Unit) {
    MtButton("Покрыть из конверта", onClick, variant = ButtonVariant.Tonal, icon = "swap_horiz")
}

/** Opens the move sheet with this envelope as the source. */
@Composable
internal fun MoveButton(onClick: () -> Unit) {
    MtButton("Перевести", onClick, variant = ButtonVariant.Outlined, icon = "swap_horiz")
}

@Composable
private fun AllocatedTab(envelope: EnvelopeUi, state: BudgetUiState.Ready, onEdit: ((Money?) -> Unit)?) {
    BreakdownTotal(envelope.allocated.total, negativeIsOver = false)
    envelope.allocated.lines.filterIsInstance<BreakdownLine.AllocationLine>().forEach { line ->
        BreakdownRow(
            icon = "input",
            title = "Распределено в ${RuDates.nominative(line.month)}",
            amount = line.amount,
            caption = if (line.amount.amountMinor < 0) "забрано из конверта больше, чем положено" else "итог распределений месяца",
        )
    }
    BreakdownSum("Распределено в ${RuDates.nominative(state.month)}", envelope.allocated.total)
    InfoPlate(
        "Распределения хранятся итогом за месяц: кто и когда добавлял, не видно.",
        modifier = Modifier.padding(top = Spacing.space3),
    )
    if (state.canEdit && onEdit != null) {
        Row(Modifier.padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space4)) { EditAmountButton(onEdit) }
    }
}

@Composable
private fun ColumnScope.SpentTab(envelope: EnvelopeUi, state: BudgetUiState.Ready) {
    val main = state.mainCurrency
    val spending = envelope.activity.lines.filterIsInstance<BreakdownLine.OperationLine>().filter { it.amount.amountMinor < 0 }
    val refunds = envelope.activity.lines.filter { it.amount.amountMinor > 0 }
    val total = -spending.map { it.amount }.sum(main)
    var limit by remember { mutableIntStateOf(SpendingWindow.PAGE_SIZE) }
    val hasMore by rememberUpdatedState(SpendingWindow.hasMore(spending.size, limit))
    val listState = rememberLazyListState()
    LaunchedEffect(listState) {
        // Once per list length: the next page arrives, the list grows, and the end has to come near again.
        snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            if (info.totalItemsCount > 0 && last >= info.totalItemsCount - LOAD_AHEAD_ITEMS && hasMore) info.totalItemsCount else -1
        }
            .distinctUntilChanged()
            .filter { it >= 0 }
            .collect { limit = SpendingWindow.nextLimit(limit) }
    }
    LazyColumn(Modifier.weight(1f, fill = false), state = listState) {
        item(key = "total") { BreakdownTotal(total, negativeIsOver = false) }
        items(SpendingWindow.shown(spending, limit)) { line ->
            OperationRow(
                title = operationTitle(line, state.names, incoming = false),
                subtitle = operationCaption(line, state.names),
                avatar = if (line.kind == OperationKind.TRANSFER) {
                    OperationAvatar.Transfer
                } else {
                    OperationAvatar.Category(envelope.visual.icon, envelope.visual.color)
                },
                amount = -line.amount,
                amountKind = AmountKind.Expense,
                onClick = {},
                secondaryAmount = state.names.operations[line.operationId]?.purchase,
                secondaryPrefix = "из",
                dense = true,
            )
        }
        item(key = "sum") { BreakdownSum("Расход за ${RuDates.nominative(state.month)}", total) }
        if (refunds.isNotEmpty()) {
            item(key = "refunds") {
                Text(
                    withCurrencyGlyphs(
                        "Возвраты ${formatAmount(refunds.map { it.amount }.sum(main), AmountSign.Plus)} не вычитаются из расхода — " +
                            "они отдельной строкой пополняют «Доступно».",
                    ),
                    style = MonetaTheme.typography.bodySmall,
                    color = MonetaTheme.colors.onSurfaceVariant,
                    modifier = Modifier.padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space3),
                )
            }
        }
    }
}
