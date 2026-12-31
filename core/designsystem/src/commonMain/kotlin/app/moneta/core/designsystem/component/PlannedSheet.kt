package app.moneta.core.designsystem.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.content.DueBadge
import app.moneta.core.designsystem.content.PlannedAvatar
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.mapping.PlannedSheetLine
import app.moneta.core.designsystem.mapping.PlannedSheetUi
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs

/**
 * Content of the sheet of a planned occurrence, for a `ModalBottomSheet` (the caller puts `DialogSystemBars()`
 * in it): the sign, the title with the badge of the date, the amount in `planned`, the lines of the occurrence, the link
 * to the rule, «Провести» and «Пропустить». A one-time rule (`ruleText == null`) has no rule link but «Изменить»
 * ([onEdit]).
 */
@Composable
fun PlannedSheetContent(
    ui: PlannedSheetUi,
    onPost: () -> Unit,
    onSkip: () -> Unit,
    onRule: () -> Unit,
    modifier: Modifier = Modifier,
    onEdit: () -> Unit = {},
) {
    val colors = MonetaTheme.colors
    val roles = MonetaTheme.roles
    BreakdownSheet(modifier.verticalScroll(rememberScrollState())) {
        Row(
            Modifier.fillMaxWidth().padding(start = Spacing.space4, end = Spacing.space4, bottom = Spacing.space2),
            horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PlannedAvatar(ui.icon)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.space1)) {
                Text(ui.title, style = roles.row.copy(fontWeight = FontWeight.SemiBold), color = colors.onSurface, maxLines = 2)
                DueBadge(ui.badge, ui.late)
            }
        }
        AmountText(
            text = formatAmount(ui.amount, ui.amountKind.sheetSign()),
            style = roles.hero,
            color = MonetaTheme.extendedColors.planned,
            modifier = Modifier.padding(horizontal = Spacing.space4, vertical = Spacing.space1),
        )
        ui.lines.forEach { SheetLine(it) }
        if (ui.ruleText != null) Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onRule)
                .heightIn(min = LineHeight)
                .padding(horizontal = Spacing.space4, vertical = Spacing.space1),
            horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MtIcon(MtIcons.PLANNED, size = 20.dp, tint = colors.onSurfaceVariant)
            Column(Modifier.weight(1f)) {
                Text("Правило", style = roles.body, color = colors.onSurface)
                Text(ui.ruleText, style = roles.sub, color = colors.onSurfaceVariant)
            }
            MtIcon("chevron_right", size = 20.dp, tint = colors.onSurfaceVariant)
        }
        PlannedSheetButtons(oneTime = ui.ruleText == null, onPost, onSkip, onEdit)
    }
}

private val LineHeight = 44.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlannedSheetButtons(oneTime: Boolean, onPost: () -> Unit, onSkip: () -> Unit, onEdit: () -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth().padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space4),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
        verticalArrangement = Arrangement.spacedBy(Spacing.space2),
    ) {
        MtButton("Провести", onPost, Modifier.height(ButtonHeight), variant = ButtonVariant.Planned, icon = "check")
        if (oneTime) MtButton("Изменить", onEdit, variant = ButtonVariant.Outlined, icon = "edit")
        MtButton("Пропустить", onSkip, variant = ButtonVariant.Outlined)
    }
}

@Composable
private fun SheetLine(line: PlannedSheetLine) {
    val colors = MonetaTheme.colors
    val style = MonetaTheme.roles.body
    Row(
        Modifier.fillMaxWidth().heightIn(min = LineHeight).padding(horizontal = Spacing.space4, vertical = Spacing.space1),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon(line.icon, size = 20.dp, tint = colors.onSurfaceVariant)
        Text(line.label, Modifier.weight(1f), style = style, color = colors.onSurface)
        Text(withCurrencyGlyphs(line.value), style = style, color = colors.onSurface)
    }
}

private fun AmountKind.sheetSign(): AmountSign = when (this) {
    AmountKind.Expense, AmountKind.PlannedExpense -> AmountSign.Minus
    AmountKind.Income, AmountKind.PlannedIncome -> AmountSign.Plus
    AmountKind.Transfer -> AmountSign.None
    AmountKind.Balance -> AmountSign.Auto
}
