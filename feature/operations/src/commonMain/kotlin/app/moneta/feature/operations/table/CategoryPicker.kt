package app.moneta.feature.operations.table

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.MtAnchoredMenu
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.operation.categoryId
import app.moneta.feature.operations.table.logic.CategoryMenu
import app.moneta.feature.operations.table.logic.EditRules
import app.moneta.feature.operations.table.logic.FieldEdit
import app.moneta.feature.operations.table.logic.noCategoryTitle
import kotlinx.datetime.yearMonth

/** The category menu of an operation, wherever it is opened from: the cell, the row menu, the key or the card. */
@Composable
internal fun CategoryPicker(host: TableHost, base: TableBase, menu: TableMenu.Category, onDismiss: () -> Unit) {
    val operation = base.row(menu.key)?.operation ?: return
    val month = operation.date.yearMonth
    val envelopes by remember(host, month) { host.model.envelopes(month) }.collectAsState(emptyMap())
    val extended = MonetaTheme.extendedColors
    val entries = remember(base, operation, envelopes, extended) {
        CategoryMenu.entries(
            mode = EditRules.categoryMode(operation.details, base.refs.names.accounts),
            categories = base.refs.categories,
            current = operation.details.categoryId(),
            envelopes = envelopes.mapValues { it.value.available.total },
            colorOf = { extended.category(it) },
            noneTitle = noCategoryTitle(operation.details, base.refs.names.accounts),
            onPick = { host.edits.apply(operation.id, FieldEdit.SetCategory(it)) },
        )
    }
    MtAnchoredMenu(menu.anchor, entries, onDismiss, searchHint = "Категория: начните печатать", width = 340.dp)
}
