package app.moneta.feature.categories.wide

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import app.moneta.core.designsystem.component.MtCardForm
import app.moneta.core.designsystem.component.MtShortcut
import app.moneta.core.designsystem.component.MtShortcuts
import app.moneta.core.designsystem.component.MtTextFormField
import app.moneta.core.designsystem.component.WideButton
import app.moneta.core.designsystem.component.WideButtonStyle
import app.moneta.core.designsystem.component.formField
import app.moneta.core.designsystem.component.menuAnchor
import app.moneta.core.designsystem.component.rememberMtFormState
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.feature.categories.logic.CategoriesTree
import app.moneta.feature.categories.logic.CategoryMessages
import app.moneta.feature.categories.logic.PayeeRowUi
import app.moneta.feature.categories.logic.PayeesList
import app.moneta.feature.categories.state.PayeeNameViewModel
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

private const val NAME_FIELD = "name"

/** The card of a payee: its name and what it is used by. [renaming] puts the cursor into the name. */
@Composable
internal fun PayeeCard(
    row: PayeeRowUi,
    renaming: Boolean,
    onClose: () -> Unit,
    onMerge: (anchor: Rect) -> Unit,
    onDelete: () -> Unit,
    onFailed: (String) -> Unit,
) {
    val viewModel = koinViewModel<PayeeNameViewModel>(parameters = { parametersOf(row.id) })
    val form = rememberMtFormState()
    // Ctrl/Cmd+Z now means this save, which has no step to undo yet, not the edit before.
    MtShortcuts { it == MtShortcut(Key.Z, command = true) && form.saving }
    var error by remember { mutableStateOf<String?>(null) }
    var anchor by remember { mutableStateOf(Rect.Zero) }
    val typed = viewModel.typed
    val colors = MonetaTheme.colors
    MtCardForm(
        title = row.name,
        dirty = typed != null && typed != row.name,
        onSave = {
            error = null
            viewModel.submit(row.name) { failure ->
                if (failure == null) {
                    form.saved()
                } else {
                    if (failure == CategoryMessages.ENTER_NAME) error = failure else onFailed(failure)
                    form.failed(NAME_FIELD)
                }
            }
        },
        onClose = onClose,
        state = form,
        idleActions = {
            WideButton("Объединить с…", { onMerge(anchor) }, Modifier.menuAnchor { anchor = it }, style = WideButtonStyle.Outlined)
            WideButton("Удалить", onDelete, style = WideButtonStyle.Text, enabled = row.deletable)
        },
    ) {
        MtTextFormField(
            label = "Название",
            value = typed ?: row.name,
            onValueChange = { viewModel.typed = it },
            modifier = Modifier.formField(form, NAME_FIELD, first = renaming),
            error = error?.takeIf { typed?.isBlank() == true },
        )
        CardLine("Обычная категория", row.category ?: "—")
        val counts = listOfNotNull(
            CategoriesTree.operationsText(row.operationCount),
            row.ruleCount.takeIf { it > 0 }?.let(PayeesList::rulesText),
        ).joinToString(" · ")
        Text(counts, style = MonetaTheme.typography.bodyMedium, color = colors.onSurface)
        if (!row.deletable) {
            Text(
                "Есть операции или регулярные платежи — объедините с другим",
                style = MonetaTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
}
