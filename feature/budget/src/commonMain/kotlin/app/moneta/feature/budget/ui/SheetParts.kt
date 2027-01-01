package app.moneta.feature.budget.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.BreakdownSheet
import app.moneta.core.designsystem.component.CategoryAvatar
import app.moneta.core.designsystem.content.OperationRowContent
import app.moneta.core.designsystem.content.PlannedRowContent
import app.moneta.core.designsystem.content.PlannedRowUiContent
import app.moneta.core.designsystem.content.SumLine
import app.moneta.core.designsystem.content.SumLinesContent
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.mapping.CategoryVisual
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationId
import app.moneta.feature.budget.state.DetailsOperation
import app.moneta.feature.budget.state.DetailsSum

/** A breakdown as a sheet with its grip; in the card of a wide window ([inSheet] is `false`) — the list alone. */
@Composable
internal fun SheetList(inSheet: Boolean, state: LazyListState, content: LazyListScope.() -> Unit) {
    if (inSheet) {
        BreakdownSheet { LazyColumn(Modifier.weight(1f, fill = false), state = state, content = content) }
    } else {
        LazyColumn(Modifier.fillMaxSize(), state = state, content = content)
    }
}

/** The name of what the sheet is about, with its sign and, under it, the group it is of. */
@Composable
internal fun SheetHead(title: String, subtitle: String? = null, visual: CategoryVisual? = null) {
    Row(
        Modifier.fillMaxWidth().padding(start = Spacing.space4, end = Spacing.space4, bottom = Spacing.space2),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (visual != null) CategoryAvatar(visual.icon, visual.color, size = 32.dp, iconSize = 18.dp)
        Column(Modifier.weight(1f)) {
            Text(title, style = MonetaTheme.roles.nav, color = MonetaTheme.colors.onSurface)
            if (subtitle != null) Text(subtitle, style = MonetaTheme.roles.sub, color = MonetaTheme.colors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun SheetHero(amount: Money, color: Color) {
    Text(
        withCurrencyGlyphs(formatAmount(amount, AmountSign.Auto)),
        style = MonetaTheme.roles.hero,
        color = color,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.padding(start = Spacing.space4, end = Spacing.space4, bottom = Spacing.space1),
    )
}

/** What a figure is made of, on a card; a figure below zero is red. */
@Composable
internal fun LinesCard(sum: DetailsSum, container: Color = MonetaTheme.colors.surfaceContainerHigh, shape: Shape = MtShapes.lg) {
    val over = MonetaTheme.extendedColors.budgetOver
    val total = sum.total
    SumLinesContent(
        sum.lines.map { SumLine(it.title, formatAmount(it.amount, it.sign), it.caption) },
        SumLine(total.title, formatAmount(total.amount, total.sign), color = if (total.amount.amountMinor < 0) over else Color.Unspecified),
        Modifier
            .padding(horizontal = Spacing.space4, vertical = Spacing.space1)
            .clip(shape)
            .background(container)
            .padding(horizontal = Spacing.space4, vertical = Spacing.space3),
    )
}

/** A row of money in a sheet; without [onOpen] or an operation behind it the row only tells. */
@Composable
internal fun MoneyLine(operation: DetailsOperation, onOpen: ((OperationId) -> Unit)?) {
    val id = operation.operationId
    val click = if (id == null || onOpen == null) Modifier else Modifier.clickable(role = Role.Button) { onOpen(id) }
    OperationRowContent(
        operation.row,
        stacked = LocalDensity.current.fontScale >= 1.5f,
        modifier = click.heightIn(min = 56.dp).padding(horizontal = Spacing.space4, vertical = Spacing.space2),
    )
}

@Composable
internal fun PlannedLine(row: PlannedRowUiContent, onClick: (() -> Unit)?) {
    val click = if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)
    PlannedRowContent(
        row,
        stacked = LocalDensity.current.fontScale >= 1.5f,
        modifier = click.heightIn(min = 56.dp).padding(horizontal = Spacing.space4, vertical = Spacing.space2),
    )
}
