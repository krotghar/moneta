package app.moneytracker.feature.operations.picker

import androidx.compose.runtime.Composable
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.operation.OperationKind
import app.moneytracker.core.model.payee.PayeeId
import app.moneytracker.core.model.tag.TagId

internal enum class CategoryPickMode { Expense, Income, TransferOptional }

/** Result of the payee picker; [categoryId] is already chosen by the picker for the operation kind. */
internal data class PayeePick(val id: PayeeId, val name: String, val categoryId: CategoryId?)

@Composable
internal fun CategoryAllPage(
    mode: CategoryPickMode,
    selected: CategoryId?,
    onPick: (CategoryId?) -> Unit,
    onBack: () -> Unit,
    onOpenCategories: () -> Unit,
) {
    // Filled in by package D.
}

@Composable
internal fun PayeePickerPage(
    kind: OperationKind,
    hasPayee: Boolean,
    onPick: (PayeePick) -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit,
) {
    // Filled in by package D.
}

@Composable
internal fun TagPickerPage(initial: Set<TagId>, onDone: (Set<TagId>) -> Unit, onBack: () -> Unit) {
    // Filled in by package D.
}
