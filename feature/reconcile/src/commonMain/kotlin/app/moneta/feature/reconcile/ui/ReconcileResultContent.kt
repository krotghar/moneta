package app.moneta.feature.reconcile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.CategoryAvatar
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtSegmentedButton
import app.moneta.core.designsystem.component.OperationAvatar
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.operation.OperationId
import app.moneta.feature.reconcile.logic.MatchedTab
import app.moneta.feature.reconcile.logic.MissingAppRowUi
import app.moneta.feature.reconcile.logic.MissingAppTab
import app.moneta.feature.reconcile.logic.MissingStatementTab
import app.moneta.feature.reconcile.logic.OperationUi
import app.moneta.feature.reconcile.logic.ReconcileTab
import app.moneta.feature.reconcile.logic.ReconcileTexts
import app.moneta.feature.reconcile.logic.ResultUi
import app.moneta.feature.reconcile.logic.SummaryUi

/** «Сверка с выпиской: итог»: balances, three tabs and their lists. */
@Composable
internal fun ReconcileResultContent(
    result: ResultUi,
    onBack: () -> Unit,
    onSelectTab: (ReconcileTab) -> Unit,
    onOpenRow: (Int) -> Unit,
    onOpenOperation: (OperationId) -> Unit,
    onShowAllMatched: () -> Unit,
    onMarkMatched: () -> Unit,
    modifier: Modifier = Modifier,
    bottomPadding: Dp = Spacing.space4,
    selection: Selection? = null,
) {
    val colors = MonetaTheme.colors
    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(start = Spacing.space1), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                MtIcon("arrow_back", contentDescription = ReconcileTexts.BACK, tint = colors.onSurface)
            }
            Column {
                Text(ReconcileTexts.RESULT_TITLE, style = MonetaTheme.typography.titleLarge, color = colors.onSurface)
                Text(
                    result.toolbarSubtitle,
                    style = MonetaTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        SummaryBlock(result.summary)
        MtSegmentedButton(
            options = result.tabLabels,
            selectedIndex = result.tab.ordinal,
            onSelect = { onSelectTab(ReconcileTab.entries[it]) },
            modifier = Modifier.padding(start = Spacing.space4, end = Spacing.space4, bottom = Spacing.space2),
            showCheck = false,
            widthByContent = true,
        )
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            when (result.tab) {
                ReconcileTab.MissingApp -> missingAppItems(result.missingApp, onOpenRow, selection)
                ReconcileTab.MissingStatement -> missingStatementItems(result.missingStatement, onOpenOperation, selection)
                ReconcileTab.Matched -> matchedItems(result.matched, onShowAllMatched, onMarkMatched)
            }
            item { Box(Modifier.height(bottomPadding)) }
        }
    }
}

@Composable
private fun SummaryBlock(summary: SummaryUi) {
    val colors = MonetaTheme.colors
    Column(
        Modifier
            .padding(start = Spacing.space4, end = Spacing.space4, bottom = Spacing.space3)
            .fillMaxWidth()
            .clip(MtShapes.lg)
            .background(colors.surfaceContainerLow)
            .padding(horizontal = Spacing.space4, vertical = Spacing.space3),
        verticalArrangement = Arrangement.spacedBy(Spacing.space1),
    ) {
        SummaryLine(summary.statementLabel, summary.statementAmount, colors.onSurfaceVariant, colors.onSurface, null)
        SummaryLine(summary.appLabel, summary.appAmount, colors.onSurfaceVariant, colors.onSurface, null)
        val accent = if (summary.balanced) MonetaTheme.extendedColors.amountIncome else MonetaTheme.extendedColors.budgetWarn
        SummaryLine(
            summary.differenceLabel,
            summary.differenceAmount,
            accent,
            accent,
            icon = if (summary.balanced) "check_circle" else "warning",
            labelWeight = FontWeight.SemiBold,
        )
        summary.caption?.let {
            Text(withCurrencyGlyphs(it), style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun SummaryLine(
    label: String,
    value: String,
    labelColor: Color,
    valueColor: Color,
    icon: String?,
    labelWeight: FontWeight? = null,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.space3), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(Spacing.space1), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) MtIcon(icon, size = 18.dp, tint = labelColor)
            Text(
                label,
                style = MonetaTheme.typography.bodyMedium.copy(fontWeight = labelWeight),
                color = labelColor,
            )
        }
        Text(withCurrencyGlyphs(value), style = MonetaTheme.amountTypography.medium, color = valueColor, maxLines = 1, softWrap = false)
    }
}

/** The open row on a wide screen, where it is highlighted; null on a narrow one. */
internal class Selection(val key: String?)

internal fun statementRowKey(index: Int): String = "row-$index"

internal fun operationRowKey(id: OperationId): String = "operation-${id.value}"

private fun Selection?.of(key: String): Boolean? = this?.let { it.key == key }

private fun LazyListScope.missingAppItems(tab: MissingAppTab, onOpenRow: (Int) -> Unit, selection: Selection?) {
    if (tab.rows.isEmpty()) {
        item(key = "empty-app") { EmptyText(ReconcileTexts.EMPTY_MISSING) }
        return
    }
    item(key = "header-app") { GroupHeader(tab.header) }
    items(tab.rows, key = { statementRowKey(it.index) }) { row ->
        StatementRowItem(row, selection.of(statementRowKey(row.index))) { onOpenRow(row.index) }
    }
}

private fun LazyListScope.missingStatementItems(
    tab: MissingStatementTab,
    onOpenOperation: (OperationId) -> Unit,
    selection: Selection?,
) {
    if (tab.rows.isEmpty()) {
        item(key = "empty-statement") { EmptyText(ReconcileTexts.EMPTY_MISSING) }
        return
    }
    item(key = "header-statement") { GroupHeader(tab.header) }
    items(tab.rows, key = { operationRowKey(it.id) }) { operation ->
        ListItem(
            avatar = { Avatar(operation.avatar) },
            title = operation.title,
            subtitle = operation.subtitle,
            amount = operation.signedAmount,
            onClick = { onOpenOperation(operation.id) },
            divider = true,
            selected = selection.of(operationRowKey(operation.id)),
        )
    }
}

private fun LazyListScope.matchedItems(
    tab: MatchedTab,
    onShowAll: () -> Unit,
    onMark: () -> Unit,
) {
    if (tab.rows.isEmpty()) {
        item(key = "empty-matched") { EmptyText(ReconcileTexts.EMPTY_MATCHED) }
        return
    }
    item(key = "header-matched") {
        Column {
            GroupHeader(tab.header)
            if (tab.pendingIds.isNotEmpty()) {
                MtButton(
                    ReconcileTexts.markInFeed(tab.pendingIds.size),
                    onMark,
                    Modifier.padding(horizontal = Spacing.space4, vertical = Spacing.space1),
                    variant = ButtonVariant.Tonal,
                    icon = "check_circle",
                )
            }
        }
    }
    items(tab.rows, key = { "matched-${it.id.value}" }) { operation ->
        ListItem(
            avatar = { Avatar(operation.avatar) },
            title = operation.title,
            subtitle = operation.subtitle,
            amount = operation.signedAmount,
            onClick = null,
            divider = false,
            verticalPadding = Spacing.space2,
            trailing = if (operation.reconciled) {
                { MtIcon("check_circle", size = 18.dp, tint = MonetaTheme.extendedColors.amountIncome, contentDescription = "Сверено с выпиской") }
            } else {
                null
            },
        )
    }
    if (tab.hiddenCount > 0) {
        item(key = "more-matched") {
            Text(
                ReconcileTexts.moreOperations(tab.hiddenCount),
                style = MonetaTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = MonetaTheme.colors.primary,
                modifier = Modifier
                    .clickable(role = Role.Button, onClick = onShowAll)
                    .padding(horizontal = Spacing.space4, vertical = Spacing.space3),
            )
        }
    }
}

@Composable
private fun GroupHeader(text: String) {
    Text(
        withCurrencyGlyphs(text),
        style = MonetaTheme.typography.bodySmall,
        color = MonetaTheme.colors.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Spacing.space4, vertical = Spacing.space1),
    )
}

@Composable
private fun EmptyText(text: String) {
    Text(
        text,
        style = MonetaTheme.typography.bodyMedium,
        color = MonetaTheme.colors.onSurfaceVariant,
        modifier = Modifier.padding(Spacing.space4),
    )
}

@Composable
private fun Avatar(avatar: OperationAvatar) {
    when (avatar) {
        is OperationAvatar.Category -> CategoryAvatar(avatar.icon, avatar.color)
        OperationAvatar.Transfer -> Box(
            Modifier.size(40.dp).clip(MtShapes.full).background(MonetaTheme.colors.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) { MtIcon(MtIcons.TRANSFER, tint = MonetaTheme.colors.onSurfaceVariant) }
    }
}

@Composable
private fun StatementRowItem(row: MissingAppRowUi, selected: Boolean?, onClick: () -> Unit) {
    ListItem(
        avatar = {
            Box(
                Modifier.size(40.dp).clip(MtShapes.full).background(MonetaTheme.colors.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) { MtIcon(row.icon, tint = MonetaTheme.colors.onSurfaceVariant) }
        },
        title = row.title,
        subtitle = row.subtitle,
        amount = row.amount,
        onClick = onClick,
        divider = true,
        hint = row.hint,
        selected = selected,
    )
}

/**
 * A row of the lists: 40 dp avatar, title and amount, subtitle and chevron or [trailing], an optional hint plate under them.
 * [selected] is null on a narrow screen; on a wide one the open row is highlighted.
 */
@Composable
private fun ListItem(
    avatar: @Composable () -> Unit,
    title: String,
    subtitle: String,
    amount: String,
    onClick: (() -> Unit)?,
    divider: Boolean,
    modifier: Modifier = Modifier,
    verticalPadding: Dp = 10.dp,
    hint: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    selected: Boolean? = null,
) {
    val colors = MonetaTheme.colors
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .then(
                    when {
                        onClick == null -> Modifier
                        selected == null -> Modifier.clickable(role = Role.Button, onClick = onClick)
                        else -> Modifier
                            .background(if (selected) colors.secondaryContainer else Color.Transparent)
                            .selectable(selected = selected, role = Role.Button, onClick = onClick)
                    },
                )
                .padding(horizontal = Spacing.space4, vertical = verticalPadding),
            horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
            verticalAlignment = Alignment.Top,
        ) {
            avatar()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space3), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        style = MonetaTheme.typography.bodyLarge,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        withCurrencyGlyphs(amount),
                        style = MonetaTheme.amountTypography.medium,
                        color = colors.onSurface,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space1), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        subtitle,
                        style = MonetaTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    when {
                        trailing != null -> trailing()
                        onClick != null -> MtIcon("chevron_right", size = 20.dp, tint = colors.onSurfaceVariant)
                    }
                }
                if (hint != null) {
                    Row(
                        Modifier
                            .padding(top = Spacing.space1)
                            .clip(MtShapes.sm)
                            // On the highlighted row the plate would merge with the highlight.
                            .background(if (selected == true) colors.surface else colors.secondaryContainer)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MtIcon("link", size = 18.dp, tint = colors.onSecondaryContainer)
                        Text(
                            withCurrencyGlyphs(hint),
                            style = MonetaTheme.typography.bodySmall,
                            color = colors.onSecondaryContainer,
                        )
                    }
                }
            }
        }
        if (divider) HorizontalDivider(color = colors.outlineVariant)
    }
}
