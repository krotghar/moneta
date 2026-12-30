package app.moneta.feature.categories.wide

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.MtCardForm
import app.moneta.core.designsystem.component.MtCardHeader
import app.moneta.core.designsystem.component.MtChipsFormField
import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.core.designsystem.component.MtMenuFormField
import app.moneta.core.designsystem.component.MtShortcut
import app.moneta.core.designsystem.component.MtShortcuts
import app.moneta.core.designsystem.component.MtTextFormField
import app.moneta.core.designsystem.component.formField
import app.moneta.core.designsystem.component.rememberMtFormState
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.mapping.categoryVisualOf
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.feature.categories.logic.CategoryIcons
import app.moneta.feature.categories.logic.PLACEHOLDER_ICON
import app.moneta.feature.categories.state.CategoryEditorState
import app.moneta.feature.categories.state.CategoryEditorViewModel
import app.moneta.feature.categories.state.CategoryOutcome
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/** What the form is opened for: an existing category, or a new one with its group and kind. */
internal data class CategoryTarget(
    val id: CategoryId?,
    val presetParent: CategoryId? = null,
    val presetKind: CategoryKind? = null,
)

private const val ICONS_PER_ROW = 6
private val kinds = listOf(CategoryKind.EXPENSE, CategoryKind.INCOME, CategoryKind.BOTH)
private val kindTexts = mapOf(CategoryKind.EXPENSE to "Расход", CategoryKind.INCOME to "Доход", CategoryKind.BOTH to "Оба")

/** The form in the card of a category; [idleActions] stand at its bottom until something is changed. */
@Composable
internal fun CategoryFormCard(
    target: CategoryTarget,
    onSaved: (CategoryId) -> Unit,
    onClosed: () -> Unit,
    idleActions: (@Composable RowScope.() -> Unit)? = null,
) {
    val viewModel = koinViewModel<CategoryEditorViewModel>(
        parameters = { parametersOf(target.id, target.presetParent, target.presetKind) },
    )
    val state by viewModel.state.collectAsState()
    val dirty by viewModel.dirty.collectAsState()
    val ready = state as? CategoryEditorState.Ready
    if (ready == null) {
        Column(Modifier.fillMaxSize()) {
            MtCardHeader("Категория", onClosed)
            if (state == CategoryEditorState.NotFound) CardHint("Категория не найдена")
        }
        return
    }
    val form = rememberMtFormState()
    // Ctrl/Cmd+Z now means this save, which has no step to undo yet, not the edit before.
    MtShortcuts { it == MtShortcut(Key.Z, command = true) && form.saving }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var invalid by remember { mutableStateOf<CategoryOutcome.Invalid?>(null) }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
    val values = ready.form
    val title = when {
        ready.isEdit -> "Изменить категорию"
        values.parentId != null -> "Новая подкатегория"
        else -> "Новая категория"
    }
    Box(Modifier.fillMaxSize()) {
        MtCardForm(
            title = title,
            dirty = dirty,
            onSave = {
                invalid = null
                viewModel.submit { outcome ->
                    when (outcome) {
                        is CategoryOutcome.Saved -> form.saved { onSaved(outcome.id) }
                        is CategoryOutcome.Invalid -> {
                            invalid = outcome
                            form.failed(outcome.field)
                        }
                        is CategoryOutcome.Failed -> {
                            form.failed()
                            scope.launch { snackbar.showSnackbar(outcome.text) }
                        }
                    }
                }
            },
            onClose = onClosed,
            state = form,
            idleActions = idleActions,
        ) {
            MtTextFormField(
                label = "Название",
                value = values.name,
                onValueChange = viewModel::setName,
                modifier = Modifier.formField(form, CategoryEditorViewModel.NAME_FIELD, first = true),
                error = invalid?.takeIf { it.field == CategoryEditorViewModel.NAME_FIELD && values.name.isBlank() }?.text,
            )
            MtChipsFormField("Вид", kinds, values.kind, viewModel::setKind, { kindTexts.getValue(it) })
            val parent = values.parentId?.let { id -> ready.parents.firstOrNull { it.id == id } }
            if (ready.hasChildren) {
                Note("Есть подкатегории, поэтому только верхний уровень")
            } else {
                val colors = MonetaTheme.extendedColors
                val entries = listOf(MtMenuEntry.Item("Без группы", selected = values.parentId == null) { viewModel.setParent(null) }) +
                    ready.parents.map { group ->
                        val visual = categoryVisualOf(group, emptyMap())
                        MtMenuEntry.Item(
                            group.name,
                            icon = visual.icon,
                            avatar = colors.category(visual.color),
                            selected = group.id == values.parentId,
                        ) { viewModel.setParent(group.id) }
                    }
                MtMenuFormField(
                    label = "Группа",
                    value = parent?.name ?: "Без группы",
                    entries = entries,
                    modifier = Modifier.formField(form, CategoryEditorViewModel.PARENT_FIELD),
                    searchHint = "Найти группу",
                    error = invalid?.takeIf { it.field == CategoryEditorViewModel.PARENT_FIELD }?.text,
                )
            }
            Note("Иконка")
            IconGrid(values.icon, withPlaceholder = parent == null, onPick = viewModel::setIcon)
            if (parent != null) {
                Note("Цвет — как у группы")
            } else {
                Note("Цвет")
                ColorRow(values.colorIndex, viewModel::setColor)
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(start = 8.dp, end = 8.dp, bottom = 60.dp))
    }
}

@Composable
private fun Note(text: String) {
    Text(text, style = MonetaTheme.typography.bodySmall, color = MonetaTheme.colors.onSurfaceVariant)
}

@Composable
private fun IconGrid(chosen: String?, withPlaceholder: Boolean, onPick: (String) -> Unit) {
    val colors = MonetaTheme.colors
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        CategoryIcons.filter { withPlaceholder || it != PLACEHOLDER_ICON }.chunked(ICONS_PER_ROW).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { icon ->
                    val selected = icon == chosen
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Box(
                            Modifier.size(36.dp).clip(MtShapes.full)
                                .background(if (selected) colors.secondaryContainer else colors.surfaceContainerHigh)
                                .selectable(selected, role = Role.RadioButton) { onPick(icon) }
                                .semantics { contentDescription = "Иконка $icon" },
                            contentAlignment = Alignment.Center,
                        ) {
                            MtIcon(icon, size = 20.dp, tint = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant)
                        }
                    }
                }
                repeat(ICONS_PER_ROW - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun ColorRow(chosen: Int, onPick: (Int) -> Unit) {
    val colors = MonetaTheme.colors
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.SpaceBetween) {
        CategoryColor.entries.forEachIndexed { index, color ->
            val selected = index == chosen
            Box(
                Modifier.size(30.dp).clip(MtShapes.full)
                    .selectable(selected, role = Role.RadioButton) { onPick(index) }
                    .semantics { contentDescription = "Цвет ${index + 1}" },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(30.dp).clip(MtShapes.full).background(MonetaTheme.extendedColors.category(color)), contentAlignment = Alignment.Center) {
                    if (selected) MtIcon("check", size = 16.dp, tint = colors.surface)
                }
                if (selected) Box(Modifier.size(30.dp).border(BorderStroke(2.dp, colors.primary), MtShapes.full))
            }
        }
    }
}
