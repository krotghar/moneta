package app.moneta.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.mapping.PlannedSheetLine
import app.moneta.core.designsystem.mapping.PlannedSheetUi
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs

/**
 * Content of the sheet of a planned occurrence, for a `ModalBottomSheet` (the caller puts `DialogSystemBars()`
 * in it): the dashed avatar, the title with «запланирована · не проведена», the amount in `planned`, the lines of the
 * occurrence, the link to the rule, the note that nothing changes until it is posted, «Провести сейчас» and
 * «Пропустить этот раз». A one-time rule (`ruleText == null`) has no rule link but «Изменить» ([onEdit]).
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
    val planned = MonetaTheme.extendedColors.planned
    BreakdownSheet(modifier.verticalScroll(rememberScrollState())) {
        Row(
            Modifier.fillMaxWidth().padding(start = Spacing.space4, end = Spacing.space4, bottom = Spacing.space1),
            horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(40.dp).dashedBorder(1.5.dp, planned, MtShapes.full), contentAlignment = Alignment.Center) {
                MtIcon(ui.icon, tint = planned)
            }
            Column(Modifier.weight(1f)) {
                Text(ui.title, style = MonetaTheme.typography.titleMedium, color = colors.onSurface, maxLines = 2)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    PlannedBadge("запланирована")
                    Text("не проведена", style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
        }
        AmountText(
            text = formatAmount(ui.amount, ui.amountKind.sheetSign()),
            style = MonetaTheme.amountTypography.large,
            color = planned,
            modifier = Modifier.padding(horizontal = Spacing.space4, vertical = Spacing.space2),
        )
        ui.lines.forEach { SheetLine(it) }
        if (ui.ruleText != null) Row(
            Modifier.fillMaxWidth().clickable(onClick = onRule).padding(horizontal = Spacing.space4, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                MtIcon(MtIcons.PLANNED, size = 20.dp, tint = colors.onSurfaceVariant)
            }
            Column(Modifier.weight(1f)) {
                Text("Правило", style = MonetaTheme.typography.bodyMedium, color = colors.onSurface)
                Text(ui.ruleText, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            MtIcon("chevron_right", size = 20.dp, tint = colors.onSurfaceVariant)
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space3)
                .clip(MtShapes.md)
                .background(colors.surfaceContainerHigh)
                .padding(Spacing.space3),
            horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
        ) {
            MtIcon("info", size = 18.dp, tint = colors.onSurfaceVariant)
            Text(withCurrencyGlyphs(ui.hint), style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        PlannedSheetButtons(oneTime = ui.ruleText == null, onPost, onSkip, onEdit)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlannedSheetButtons(oneTime: Boolean, onPost: () -> Unit, onSkip: () -> Unit, onEdit: () -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth().padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space4),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
        verticalArrangement = Arrangement.spacedBy(Spacing.space2),
    ) {
        MtButton("Провести сейчас", onPost, Modifier.height(ButtonHeight), variant = ButtonVariant.Planned, icon = "check")
        if (oneTime) {
            MtButton("Изменить", onEdit, variant = ButtonVariant.Outlined, icon = "edit")
            MtButton("Пропустить", onSkip, variant = ButtonVariant.Outlined)
        } else {
            MtButton("Пропустить этот раз", onSkip, variant = ButtonVariant.Outlined)
        }
    }
}

@Composable
private fun SheetLine(line: PlannedSheetLine) {
    val colors = MonetaTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.space4, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            MtIcon(line.icon, size = 20.dp, tint = colors.onSurfaceVariant)
        }
        Column(Modifier.weight(1f)) {
            Text(line.label, style = MonetaTheme.typography.bodyMedium, color = colors.onSurface)
            if (line.caption != null) {
                Text(line.caption, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        Text(withCurrencyGlyphs(line.value), style = MonetaTheme.typography.bodyMedium, color = colors.onSurface)
    }
}

private fun AmountKind.sheetSign(): AmountSign = when (this) {
    AmountKind.Expense, AmountKind.PlannedExpense -> AmountSign.Minus
    AmountKind.Income, AmountKind.PlannedIncome -> AmountSign.Plus
    AmountKind.Transfer -> AmountSign.None
    AmountKind.Balance -> AmountSign.Auto
}
