package app.moneta.feature.budget.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.recurring.RecurringOperationId
import kotlinx.datetime.LocalDate
import app.moneta.feature.budget.state.AllocateEditor
import app.moneta.feature.budget.state.BudgetUiState
import app.moneta.feature.budget.state.EnvelopeGroupUi
import app.moneta.feature.budget.state.EnvelopeUi
import app.moneta.feature.budget.state.SpendingWindow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.datetime.minusMonth
import kotlinx.datetime.plusMonth
import app.moneta.core.designsystem.component.BreakdownLine as BreakdownRow

private const val GROUP_LOAD_AHEAD_ITEMS = 20

/**
 * Breakdown of a group (the parent category with subcategories): the parent's own money and the subcategories. [onEdit]
 * edits the own envelope (the amount to start from, null — as allocated); [onOpenChild] opens a subcategory.
 */
@Composable
internal fun GroupSheet(
    state: BudgetUiState.Ready,
    group: EnvelopeGroupUi,
    onEdit: ((Money?) -> Unit)?,
    onOpenChild: (CategoryId) -> Unit,
    onPostRecurring: ((RecurringOperationId, LocalDate) -> Unit)? = null,
    onRelease: (() -> Unit)? = null,
    onMove: ((Money?) -> Unit)? = null,
) {
    var tab by remember { mutableIntStateOf(0) }
    val scroll = rememberScrollState()
    val pool = group.own ?: state.envelopes.firstOrNull { it.categoryId == group.categoryId }
    val children = state.envelopes.filter { it.parentId == group.categoryId }.sortedBy { it.name.lowercase() }
    BreakdownSheet(if (tab == 2) Modifier else Modifier.verticalScroll(scroll)) {
        Row(
            Modifier.fillMaxWidth().padding(start = Spacing.space4, end = Spacing.space4, bottom = Spacing.space3),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CategoryAvatar(group.visual.icon, group.visual.color, size = 32.dp, iconSize = 18.dp)
            Text(
                "${group.name} · ${RuDates.nominative(state.month)}",
                style = MonetaTheme.typography.titleMedium,
                color = MonetaTheme.colors.onSurface,
                modifier = Modifier.weight(1f),
            )
            val available = group.available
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
        MtSegmentedButton(
            options = listOf("Доступно", "Распределено", "Расход"),
            selectedIndex = tab,
            onSelect = { tab = it },
            modifier = Modifier.padding(start = Spacing.space4, end = Spacing.space4, bottom = Spacing.space3),
        )
        when (tab) {
            0 -> GroupAvailableTab(state, group, pool, children, onEdit, onOpenChild, onPostRecurring, onRelease, onMove)
            1 -> GroupAllocatedTab(state, group, pool, children, onEdit)
            else -> GroupSpentTab(state, group, children + listOfNotNull(pool))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupAvailableTab(
    state: BudgetUiState.Ready,
    group: EnvelopeGroupUi,
    pool: EnvelopeUi?,
    children: List<EnvelopeUi>,
    onEdit: ((Money?) -> Unit)?,
    onOpenChild: (CategoryId) -> Unit,
    onPostRecurring: ((RecurringOperationId, LocalDate) -> Unit)?,
    onRelease: (() -> Unit)?,
    onMove: ((Money?) -> Unit)?,
) {
    val main = state.mainCurrency
    val total = group.available ?: (group.allocated - group.spent)
    BreakdownTotal(total)
    ListHeader(title = "Из чего")
    if (pool != null) {
        val gave = pool.covered?.lines?.filterIsInstance<BreakdownLine.CoveredChildLine>().orEmpty()
        BreakdownRow(
            icon = group.visual.icon,
            title = group.name,
            amount = pool.available?.total ?: (pool.allocated.total + pool.activity.total),
            caption = if (gave.isNotEmpty()) {
                "свои деньги · покрыл перерасход ${formatAmount(-gave.map { it.amount }.sum(main), AmountSign.None)}"
            } else {
                "свои деньги, без подкатегорий"
            },
        )
    }
    children.forEach { child ->
        val covered = child.covered?.total?.takeIf { it.amountMinor > 0 }
        val available = child.available?.total
        BreakdownRow(
            icon = child.visual.icon,
            title = child.name,
            amount = available ?: (child.allocated.total + child.activity.total),
            caption = when {
                covered != null && available != null && available.amountMinor < 0 ->
                    "перерасход ${formatAmount(covered - available, AmountSign.None)}, покрыто ${formatAmount(covered, AmountSign.None)}"
                covered != null -> "перерасход ${formatAmount(covered, AmountSign.None)} покрыт родителем"
                else -> envelopeCaptionVariants(child).first()
            },
            onClick = { onOpenChild(child.categoryId) },
        )
    }
    BreakdownSum("Доступно в группе", total, color = if (total.amountMinor < 0) MonetaTheme.extendedColors.budgetOver else Color.Unspecified)

    if (pool != null) PoolBlock(state, group, pool, children, onPostRecurring)

    if (pool != null && pool.archived && onRelease != null && state.canEdit && (pool.available?.total?.amountMinor ?: 0L) > 0L) {
        Row(Modifier.padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space4)) {
            MtButton("Вернуть остаток в Свободные", onRelease, variant = ButtonVariant.Outlined, icon = "undo")
        }
    }

    if (!state.canEdit || onEdit == null || pool == null) return
    val uncovered = group.uncovered
    val poolMinus = Money(maxOf(0L, -(pool.available?.total?.amountMinor ?: 0L)), main)
    val missing = group.uncoveredTotal + poolMinus
    if (missing.amountMinor > 0) {
        BreakdownAlert(groupWarning(state, group, poolMinus), modifier = Modifier.padding(top = Spacing.space4))
        FlowRow(
            Modifier.fillMaxWidth().padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space4),
            horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
            verticalArrangement = Arrangement.spacedBy(Spacing.space2),
        ) {
            MtButton(
                "Покрыть из Свободных · ${AllocateEditor.plain(missing)}",
                { onEdit(pool.allocated.total + missing) },
                icon = "input",
            )
            onMove?.let { CoverFromEnvelopeButton { it(missing) } }
            MtButton("Изменить сумму", { onEdit(null) }, variant = ButtonVariant.Outlined, icon = "edit")
        }
    } else {
        FlowRow(
            Modifier.fillMaxWidth().padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space4),
            horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
            verticalArrangement = Arrangement.spacedBy(Spacing.space2),
        ) {
            MtButton("Изменить сумму", { onEdit(null) }, variant = ButtonVariant.Outlined, icon = "edit")
            if (!pool.archived) onMove?.let { MoveButton { it(null) } }
        }
    }
}

/** What is not covered in the group and what happens to it; [poolMinus] — the own envelope's own minus. */
internal fun groupWarning(state: BudgetUiState.Ready, group: EnvelopeGroupUi, poolMinus: Money): String {
    val uncovered = group.uncovered
    val parts = listOfNotNull(
        "перерасход напрямую на ${formatAmount(poolMinus, AmountSign.None)}".takeIf { poolMinus.amountMinor > 0 },
        if (uncovered.isEmpty()) {
            null
        } else {
            val who = if (uncovered.size == 1) "${uncovered.single().name} в минусе" else "подкатегории в минусе"
            "$who на ${formatAmount(group.uncoveredTotal, AmountSign.None)}"
        },
    )
    val lead = if (uncovered.isNotEmpty()) "Родителю не хватило: " else ""
    return (lead + parts.joinToString(", ")).replaceFirstChar { it.uppercase() } + ". Если не покрыть до конца " +
        "${RuDates.genitive(state.month)}, сумма спишется из Свободных ${RuDates.genitive(state.month.plusMonth())}."
}

/** «Свои деньги «Коммуналка»»: carryover, allocation, direct spending and what it gave to the subcategories. */
@Composable
private fun PoolBlock(
    state: BudgetUiState.Ready,
    group: EnvelopeGroupUi,
    pool: EnvelopeUi,
    children: List<EnvelopeUi>,
    onPostRecurring: ((RecurringOperationId, LocalDate) -> Unit)?,
) {
    val main = state.mainCurrency
    ListHeader(title = "Свои деньги «${group.name}»")
    val carry = pool.carryover
    if (carry != null) {
        val previous = state.month.minusMonth()
        val overspent = overspendingOf(state, pool.categoryId)
        BreakdownRow(
            icon = "history",
            title = "Перенос с ${RuDates.genitive(previous)}",
            amount = carry.total,
            caption = overspent?.let {
                "перерасход ${RuDates.genitive(previous)} (${formatAmount(it.amount, AmountSign.None)}) списан из Свободных ${RuDates.genitive(state.month)}"
            },
        )
    }
    BreakdownRow(icon = "input", title = "Распределено в ${RuDates.nominative(state.month)}", amount = pool.allocated.total)
    val spending = pool.activity.lines.filter { it.amount.amountMinor < 0 }
    val refunds = pool.activity.lines.filterIsInstance<BreakdownLine.OperationLine>().filter { it.amount.amountMinor > 0 }
    BreakdownRow(
        icon = "receipt_long",
        title = "Расход напрямую",
        amount = spending.map { it.amount }.sum(main),
        caption = "операции с категорией «${group.name}» без подкатегории",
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
    pool.covered?.lines?.filterIsInstance<BreakdownLine.CoveredChildLine>().orEmpty().forEach { line ->
        val child = children.firstOrNull { it.categoryId == line.childId }
        BreakdownRow(
            icon = "south_east",
            title = "Покрыл перерасход: ${child?.name.orEmpty()}",
            amount = line.amount,
            caption = child?.let { childCoverCaption(it, main) },
        )
    }
    val sum = pool.available?.total ?: (pool.allocated.total + pool.activity.total)
    BreakdownSum("Свои деньги", sum, color = if (sum.amountMinor < 0) MonetaTheme.extendedColors.budgetOver else Color.Unspecified)
    val expected = pool.expected
    val expectedLines = expected?.lines?.filterIsInstance<BreakdownLine.ExpectedRecurringLine>().orEmpty()
    if (expected != null && expectedLines.isNotEmpty()) {
        ExpectedRecurringBlock(pool, expected.total, expectedLines, state, onPostRecurring)
    }
}

private fun childCoverCaption(child: EnvelopeUi, main: app.moneta.core.model.money.CurrencyCode): String {
    val available = child.available?.total
    val covered = child.covered?.total ?: Money.zero(main)
    val spent = -child.activity.lines.map { it.amount }.filter { it.amountMinor < 0 }.sum(main)
    val had = (child.carryover?.total ?: Money.zero(main)) + child.allocated.total
    return if (available != null && available.amountMinor < 0) {
        "нужно было ${formatAmount(covered - available, AmountSign.None)} — отдал всё, что было"
    } else {
        "${child.name} потратил ${formatAmount(spent, AmountSign.None)} при ${formatAmount(had, AmountSign.None)} в конверте"
    }
}

@Composable
private fun GroupAllocatedTab(
    state: BudgetUiState.Ready,
    group: EnvelopeGroupUi,
    pool: EnvelopeUi?,
    children: List<EnvelopeUi>,
    onEdit: ((Money?) -> Unit)?,
) {
    BreakdownTotal(group.allocated, negativeIsOver = false)
    if (pool != null) BreakdownRow(icon = group.visual.icon, title = group.name, caption = "свои деньги", amount = pool.allocated.total)
    children.forEach { BreakdownRow(icon = it.visual.icon, title = it.name, amount = it.allocated.total) }
    BreakdownSum("Распределено в ${RuDates.nominative(state.month)}", group.allocated)
    if (state.canEdit && onEdit != null && pool != null) {
        Row(Modifier.padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space4)) {
            MtButton("Изменить сумму", { onEdit(null) }, variant = ButtonVariant.Outlined, icon = "edit")
        }
    }
}

@Composable
private fun ColumnScope.GroupSpentTab(state: BudgetUiState.Ready, group: EnvelopeGroupUi, members: List<EnvelopeUi>) {
    val main = state.mainCurrency
    val visualById = members.associate { it.categoryId to it.visual }
    val spending = members.flatMap { it.activity.lines }
        .filterIsInstance<BreakdownLine.OperationLine>()
        .filter { it.amount.amountMinor < 0 }
        .sortedByDescending { it.date }
    val total = -spending.map { it.amount }.sum(main)
    var limit by remember { mutableIntStateOf(SpendingWindow.PAGE_SIZE) }
    val hasMore by rememberUpdatedState(SpendingWindow.hasMore(spending.size, limit))
    val listState = rememberLazyListState()
    LaunchedEffect(listState) {
        snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            if (info.totalItemsCount > 0 && last >= info.totalItemsCount - GROUP_LOAD_AHEAD_ITEMS && hasMore) info.totalItemsCount else -1
        }
            .distinctUntilChanged()
            .filter { it >= 0 }
            .collect { limit = SpendingWindow.nextLimit(limit) }
    }
    LazyColumn(Modifier.weight(1f, fill = false), state = listState) {
        item(key = "total") { BreakdownTotal(total, negativeIsOver = false) }
        items(SpendingWindow.shown(spending, limit)) { line ->
            val visual = visualById[line.categoryId] ?: group.visual
            OperationRow(
                title = operationTitle(line, state.names, incoming = false),
                subtitle = operationCaption(line, state.names),
                avatar = if (line.kind == OperationKind.TRANSFER) OperationAvatar.Transfer else OperationAvatar.Category(visual.icon, visual.color),
                amount = -line.amount,
                amountKind = AmountKind.Expense,
                onClick = {},
                secondaryAmount = state.names.operations[line.operationId]?.purchase,
                secondaryPrefix = "из",
                dense = true,
            )
        }
        item(key = "sum") { BreakdownSum("Расход за ${RuDates.nominative(state.month)}", total) }
    }
}
