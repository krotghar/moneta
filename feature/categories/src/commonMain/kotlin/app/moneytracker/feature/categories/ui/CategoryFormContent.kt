package app.moneytracker.feature.categories.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.moneytracker.core.designsystem.component.ButtonVariant
import app.moneytracker.core.designsystem.component.CategoryAvatar
import app.moneytracker.core.designsystem.component.MtButton
import app.moneytracker.core.designsystem.component.MtSegmentedButton
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.theme.CategoryColor
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.MtShapes
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.feature.categories.logic.CategoryIcons
import app.moneytracker.feature.categories.state.CategoryEditorState
import app.moneytracker.feature.categories.state.CategoryEditorViewModel

private const val ICONS_PER_ROW = 8
private val ICON_ROW_GAP = 6.dp
private val kindOptions = listOf("Расход", "Доход", "Оба")
private val kinds = listOf(CategoryKind.EXPENSE, CategoryKind.INCOME, CategoryKind.BOTH)

/** Category form shared by the editor screen and the bottom sheet of the categories screen. */
@Composable
internal fun CategoryFormContent(state: CategoryEditorState.Ready, viewModel: CategoryEditorViewModel, modifier: Modifier = Modifier) {
    val colors = MoneyTrackerTheme.colors
    val form = state.form
    var confirmDelete by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().padding(horizontal = Spacing.space4), verticalArrangement = Arrangement.spacedBy(Spacing.space4)) {
        OutlinedTextField(
            value = form.name,
            onValueChange = viewModel::setName,
            label = { Text("Название") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        MtSegmentedButton(kindOptions, kinds.indexOf(form.kind), { viewModel.setKind(kinds[it]) }, Modifier.fillMaxWidth())
        ParentField(state, viewModel)
        Section("Иконка") {
            Column(verticalArrangement = Arrangement.spacedBy(ICON_ROW_GAP)) {
                CategoryIcons.chunked(ICONS_PER_ROW).forEach { rowIcons ->
                    Row(Modifier.fillMaxWidth()) {
                        rowIcons.forEach { icon ->
                            val chosen = icon == form.icon
                            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                Box(
                                    Modifier.size(40.dp).clip(MtShapes.full)
                                        .background(if (chosen) colors.secondaryContainer else colors.surfaceContainerHigh)
                                        .clickable(role = Role.RadioButton) { viewModel.setIcon(icon) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    MtIcon(icon, size = 22.dp, tint = if (chosen) colors.onSecondaryContainer else colors.onSurfaceVariant)
                                }
                            }
                        }
                        repeat(ICONS_PER_ROW - rowIcons.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        Section("Цвет") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                CategoryColor.entries.forEachIndexed { index, color ->
                    val chosen = index == form.colorIndex
                    Box(
                        Modifier.size(36.dp).clip(MtShapes.full)
                            .clickable(role = Role.RadioButton) { viewModel.setColor(index) }
                            .semantics { contentDescription = "Цвет ${index + 1}" },
                        contentAlignment = Alignment.Center,
                    ) {
                        CategoryAvatar("check".takeIf { chosen } ?: "", color, size = 36.dp, iconSize = 18.dp)
                        if (chosen) Box(Modifier.size(36.dp).border(BorderStroke(2.dp, colors.primary), MtShapes.full))
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("В архиве", style = MoneyTrackerTheme.typography.bodyLarge, color = colors.onSurface, modifier = Modifier.weight(1f))
            Switch(checked = form.archived, onCheckedChange = viewModel::setArchived)
        }
        MtButton("Сохранить", viewModel::save, Modifier.fillMaxWidth())
        if (state.isEdit) {
            MtButton("Удалить", { confirmDelete = true }, Modifier.fillMaxWidth(), variant = ButtonVariant.Text, icon = "delete", contentColor = colors.error)
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Удалить категорию?") },
            text = { Text("Категорию без операций и подкатегорий можно удалить. Иначе отправьте её в архив.") },
            confirmButton = {
                MtButton("Удалить", { confirmDelete = false; viewModel.delete() }, variant = ButtonVariant.Text, contentColor = colors.error)
            },
            dismissButton = { MtButton("Отмена", { confirmDelete = false }, variant = ButtonVariant.Text) },
        )
    }
}

@Composable
private fun ParentField(state: CategoryEditorState.Ready, viewModel: CategoryEditorViewModel) {
    val colors = MoneyTrackerTheme.colors
    if (state.hasChildren) {
        Text(
            "У категории есть подкатегории — она может быть только верхнего уровня",
            style = MoneyTrackerTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
        return
    }
    var open by remember { mutableStateOf(false) }
    val current = state.parents.firstOrNull { it.id == state.form.parentId }
    Box {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(MtShapes.md).background(colors.surfaceContainerHigh)
                .clickable(role = Role.DropdownList) { open = true }.padding(horizontal = Spacing.space4),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
        ) {
            Text("Родитель", style = MoneyTrackerTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            Text(
                current?.name ?: "Без родителя",
                style = MoneyTrackerTheme.typography.bodyLarge,
                color = colors.onSurface,
                modifier = Modifier.weight(1f),
            )
            MtIcon("arrow_drop_down", tint = colors.onSurfaceVariant)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Без родителя") }, onClick = { open = false; viewModel.setParent(null) })
            state.parents.forEach { parent ->
                DropdownMenuItem(text = { Text(parent.name) }, onClick = { open = false; viewModel.setParent(parent.id) })
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.space2)) {
        Text(title, style = MoneyTrackerTheme.typography.labelLarge, color = MoneyTrackerTheme.colors.onSurfaceVariant)
        content()
    }
}
