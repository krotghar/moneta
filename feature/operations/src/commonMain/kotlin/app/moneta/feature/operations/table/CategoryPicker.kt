package app.moneta.feature.operations.table

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.MtAnchoredMenu
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.category.Category
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.categoryId
import app.moneta.core.model.operation.payeeId
import app.moneta.feature.operations.picker.logic.PayeeStats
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
            guess = base.usualCategory(operation),
            envelopes = envelopes.mapValues { it.value.available.total },
            colorOf = { extended.category(it) },
            noneTitle = noCategoryTitle(operation.details, base.refs.names.accounts),
            onPick = { host.edits.apply(operation.id, FieldEdit.SetCategory(it)) },
        )
    }
    MtAnchoredMenu(menu.anchor, entries, onDismiss, searchHint = "Категория: начните печатать", width = 340.dp)
}

/** What the payee of [operation] was put into last time; `null` for transfers and debts. */
internal fun TableBase.usualCategory(operation: Operation): Category? {
    val details = operation.details
    if (details !is OperationDetails.Expense && details !is OperationDetails.Income) return null
    val payee = details.payeeId() ?: return null
    return PayeeStats.usualCategory(payee, details.kind, operations.rows.mapNotNull { it.operation }, refs.categories, except = operation.id)
}
