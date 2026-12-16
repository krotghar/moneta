package app.moneta.feature.reconcile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.MtAdaptiveSheet
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.OperationRow
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.operation.OperationId
import app.moneta.feature.reconcile.logic.OperationUi
import app.moneta.feature.reconcile.logic.ReconcileTexts
import app.moneta.feature.reconcile.logic.SheetUi

/** What the buttons of the sheet do; every action closes the sheet. */
internal class SheetActions(
    val onDismiss: () -> Unit,
    val onLinkAndFix: (rowIndex: Int, operationId: OperationId) -> Unit,
    val onAddAsOperation: (rowIndex: Int) -> Unit,
    val onIgnoreRow: (rowIndex: Int) -> Unit,
    val onKeep: (OperationId) -> Unit,
    val onMove: (OperationId, AccountId) -> Unit,
    val onDelete: (OperationId) -> Unit,
)

/**
 * «Перенести на другой счёт» is choosing the account. Held by the screen: the content moves between the sheet and the
 * right column when the window crosses the width threshold.
 */
internal typealias MovingState = MutableState<Boolean>

/** «Сверка: действия со строкой»: the actions on one row of the statement or one operation of the app. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReconcileRowSheet(sheet: SheetUi, actions: SheetActions, moving: MovingState) {
    MtAdaptiveSheet(onDismissRequest = actions.onDismiss, showDragHandle = false) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = Spacing.space6)) {
            Box(Modifier.fillMaxWidth().padding(top = Spacing.space2, bottom = Spacing.space2), contentAlignment = Alignment.Center) {
                Box(Modifier.width(32.dp).height(4.dp).clip(MtShapes.full).background(MonetaTheme.colors.outlineVariant))
            }
            ReconcileRowContent(sheet, actions, moving)
        }
    }
}

/** The same actions in the right column of the wide result. */
@Composable
internal fun ReconcileRowPanel(sheet: SheetUi, actions: SheetActions, moving: MovingState) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = Spacing.space4, bottom = Spacing.space6)) {
        Column(Modifier.widthIn(max = PANEL_CONTENT_WIDTH)) {
            ReconcileRowContent(sheet, actions, moving)
        }
    }
}

// As wide as the sheet on a large phone: the buttons and the values to the right do not stretch across the window.
private val PANEL_CONTENT_WIDTH = 560.dp

@Composable
private fun ReconcileRowContent(sheet: SheetUi, actions: SheetActions, moving: MovingState) {
    when (sheet) {
        is SheetUi.MissingApp -> MissingAppContent(sheet, actions)
        is SheetUi.MissingStatement -> MissingStatementContent(sheet, actions, moving)
    }
}

/** Which item of the result lists [this] is about: the key of its row in the list. */
internal fun SheetUi.selectionKey(): String = when (this) {
    is SheetUi.MissingApp -> statementRowKey(index)
    is SheetUi.MissingStatement -> operationRowKey(operation.id)
}

@Composable
private fun MissingAppContent(sheet: SheetUi.MissingApp, actions: SheetActions) {
    val colors = MonetaTheme.colors
    Column(Modifier.padding(horizontal = Spacing.space4), verticalArrangement = Arrangement.spacedBy(Spacing.space1)) {
        Overline("receipt", ReconcileTexts.SHEET_STATEMENT_ROW)
        Text(sheet.name, style = MonetaTheme.typography.titleMedium, color = colors.onSurface)
        Text(withCurrencyGlyphs(sheet.total), style = MonetaTheme.amountTypography.large, color = colors.onSurface, maxLines = 1, softWrap = false)
    }
    Column(Modifier.padding(top = Spacing.space2)) {
        Line("event", ReconcileTexts.SHEET_DATE, sheet.dateNote, sheet.dateText)
        Line("payments", ReconcileTexts.SHEET_AMOUNT, ReconcileTexts.SHEET_AMOUNT_NOTE, sheet.amountText)
        Line("notes", ReconcileTexts.SHEET_DESCRIPTION, sheet.details.ifEmpty { null }, null)
    }
    val candidate = sheet.candidate
    if (candidate != null) {
        Text(
            ReconcileTexts.SHEET_SIMILAR.uppercase(),
            style = MonetaTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space3, bottom = Spacing.space1),
        )
        FramedOperation(candidate)
    }
    Column(
        Modifier.padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space4),
        verticalArrangement = Arrangement.spacedBy(Spacing.space2),
    ) {
        if (candidate != null && sheet.linkText != null) {
            MtButton(sheet.linkText, { actions.onLinkAndFix(sheet.index, candidate.id) }, Modifier.fillMaxWidth(), icon = "link")
        }
        MtButton(
            ReconcileTexts.ADD_AS_OPERATION,
            { actions.onAddAsOperation(sheet.index) },
            Modifier.fillMaxWidth(),
            variant = ButtonVariant.Tonal,
            icon = "add",
        )
        MtButton(
            ReconcileTexts.IGNORE_ROW,
            { actions.onIgnoreRow(sheet.index) },
            Modifier.fillMaxWidth(),
            variant = ButtonVariant.Text,
            icon = "visibility_off",
        )
    }
}

@Composable
private fun MissingStatementContent(sheet: SheetUi.MissingStatement, actions: SheetActions, moving: MovingState) {
    val colors = MonetaTheme.colors
    val picking = moving.value
    Column(Modifier.padding(horizontal = Spacing.space4)) {
        Overline("phone_iphone", ReconcileTexts.SHEET_APP_OPERATION)
    }
    if (picking) {
        Text(
            ReconcileTexts.MOVE_TITLE,
            style = MonetaTheme.typography.titleMedium,
            color = colors.onSurface,
            modifier = Modifier.padding(horizontal = Spacing.space4, vertical = Spacing.space2),
        )
        sheet.moveTargets.forEach { target ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { actions.onMove(sheet.operation.id, target.id) }
                    .padding(horizontal = Spacing.space4, vertical = Spacing.space3),
                horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MtIcon(target.icon, tint = colors.onSurfaceVariant)
                Text(target.name, style = MonetaTheme.typography.bodyLarge, color = colors.onSurface)
            }
        }
        MtButton(
            ReconcileTexts.BACK,
            { moving.value = false },
            Modifier.padding(horizontal = Spacing.space4),
            variant = ButtonVariant.Text,
            icon = "arrow_back",
        )
        return
    }
    FramedOperation(sheet.operation, Modifier.padding(top = Spacing.space1))
    sheet.notes.forEach { note ->
        Row(
            Modifier
                .padding(start = Spacing.space3, end = Spacing.space3, top = Spacing.space3)
                .fillMaxWidth()
                .clip(MtShapes.md)
                .background(colors.surfaceContainerHigh)
                .padding(Spacing.space3),
            horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
        ) {
            MtIcon("info", size = 18.dp, tint = colors.onSurfaceVariant)
            Text(withCurrencyGlyphs(note), style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
    Column(
        Modifier.padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space4),
        verticalArrangement = Arrangement.spacedBy(Spacing.space2),
    ) {
        MtButton(ReconcileTexts.KEEP, { actions.onKeep(sheet.operation.id) }, Modifier.fillMaxWidth(), icon = "schedule")
        if (sheet.moveTargets.isNotEmpty()) {
            MtButton(
                ReconcileTexts.MOVE,
                { moving.value = true },
                Modifier.fillMaxWidth(),
                variant = ButtonVariant.Tonal,
                icon = "swap_horiz",
            )
        }
        MtButton(
            ReconcileTexts.DELETE,
            { actions.onDelete(sheet.operation.id) },
            Modifier.fillMaxWidth(),
            variant = ButtonVariant.Text,
            icon = "delete",
            contentColor = colors.error,
        )
    }
}

@Composable
private fun Overline(icon: String, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space1), verticalAlignment = Alignment.CenterVertically) {
        MtIcon(icon, size = 18.dp, tint = MonetaTheme.colors.onSurfaceVariant)
        Text(text, style = MonetaTheme.typography.labelMedium, color = MonetaTheme.colors.onSurfaceVariant)
    }
}

@Composable
private fun Line(icon: String, label: String, small: String?, value: String?) {
    val colors = MonetaTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.space4, vertical = Spacing.space2),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon(icon, size = 20.dp, tint = colors.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(label, style = MonetaTheme.typography.bodyMedium, color = colors.onSurface)
            if (small != null) Text(small, style = MonetaTheme.typography.bodySmall.copy(fontSize = 12.sp), color = colors.onSurfaceVariant)
        }
        if (value != null) {
            Text(withCurrencyGlyphs(value), style = MonetaTheme.amountTypography.medium, color = colors.onSurface, maxLines = 1, softWrap = false)
        }
    }
}

@Composable
private fun FramedOperation(operation: OperationUi, modifier: Modifier = Modifier) {
    Box(
        modifier
            .padding(horizontal = Spacing.space4)
            .fillMaxWidth()
            .clip(MtShapes.md)
            .border(1.dp, MonetaTheme.colors.outlineVariant, MtShapes.md),
    ) {
        OperationRow(
            title = operation.title,
            subtitle = operation.subtitle,
            avatar = operation.avatar,
            amount = operation.amount,
            amountKind = operation.amountKind,
            onClick = {},
            dense = true,
            reconciled = operation.reconciled,
        )
    }
}
