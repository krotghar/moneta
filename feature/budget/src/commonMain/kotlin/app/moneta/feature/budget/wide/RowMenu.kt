package app.moneta.feature.budget.wide

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.MtAnchoredMenu
import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.feature.budget.state.AllocateEditor
import app.moneta.feature.budget.state.QuickAmount

private val MENU_WIDTH = 320.dp

/** The menu of an envelope row; a `null` action is not offered. */
@Composable
internal fun RowMenu(
    at: Offset,
    quick: List<QuickAmount>,
    onQuick: (QuickAmount) -> Unit,
    onEdit: (() -> Unit)?,
    onTake: (() -> Unit)?,
    onOpenCard: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val entries = buildList {
        if (onEdit != null) add(MtMenuEntry.Item("Изменить сумму", icon = "edit", onClick = onEdit))
        quick.forEach { add(MtMenuEntry.Item(it.label, icon = quickIcon(it.kind), trailing = AllocateEditor.plain(it.amount)) { onQuick(it) }) }
        if (onTake != null) add(MtMenuEntry.Item("Взять из другого конверта…", icon = "swap_horiz", onClick = onTake))
        if (onOpenCard != null) add(MtMenuEntry.Item("Открыть карточку", icon = "side_navigation", onClick = onOpenCard))
    }
    MtAnchoredMenu(Rect(at, at), entries, onDismiss, width = MENU_WIDTH)
}
