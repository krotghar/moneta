package app.moneta.feature.categories.ui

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
import app.moneta.core.designsystem.component.CategoryAvatar
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtSegmentedButton
import app.moneta.core.designsystem.format.ruPlural
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.mapping.categoryVisualOf
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.model.category.CategoryKind
import app.moneta.feature.categories.logic.CategoryIcons
import app.moneta.feature.categories.logic.PLACEHOLDER_ICON
import app.moneta.feature.categories.state.CategoryEditorState
import app.moneta.feature.categories.state.CategoryEditorViewModel

private const val ICONS_PER_ROW = 8
private val ICON_ROW_GAP = 6.dp
private val kindOptions = listOf("Расход", "Доход", "Оба")
private val kinds = listOf(CategoryKind.EXPENSE, CategoryKind.INCOME, CategoryKind.BOTH)

/** Category form shared by the editor screen and the bottom sheet of the categories screen. */
@Composable
internal fun CategoryFormContent(
    state: CategoryEditorState.Ready,
    viewModel: CategoryEditorViewModel,
    modifier: Modifier = Modifier,
    showSaveButton: Boolean = true,
) {
    val colors = MonetaTheme.colors
    val form = state.form
    val parent = form.parentId?.let { id -> state.parents.firstOrNull { it.id == id } }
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
        Section("Иконка", hint = parent?.let { "Можно не выбирать — тогда иконка родителя «${it.name}»" }) {
            Column(verticalArrangement = Arrangement.spacedBy(ICON_ROW_GAP)) {
                CategoryIcons.filter { parent == null || it != PLACEHOLDER_ICON }.chunked(ICONS_PER_ROW).forEach { rowIcons ->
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
        if (parent != null) {
            Row(
                Modifier.fillMaxWidth().clip(MtShapes.md).background(colors.surfaceContainerHigh)
                    .padding(horizontal = Spacing.space3, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
            ) {
                MtIcon("palette", size = 18.dp, tint = colors.onSurfaceVariant)
                Text(
                    "Цвет — как у родителя «${parent.name}»: подкатегории одной группы одного цвета.",
                    style = MonetaTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        } else Section("Цвет") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                CategoryColor.entries.forEachIndexed { index, color ->
                    val chosen = index == form.colorIndex
                    Box(
                        Modifier.size(36.dp).clip(MtShapes.full)
                            .clickable(role = Role.RadioButton) { viewModel.setColor(index) }
                            .semantics { contentDescription = "Цвет ${index + 1}" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.size(36.dp).clip(MtShapes.full).background(MonetaTheme.extendedColors.category(color)), contentAlignment = Alignment.Center) {
                            if (chosen) MtIcon("check", size = 18.dp, tint = colors.surface)
                        }
                        if (chosen) Box(Modifier.size(36.dp).border(BorderStroke(2.dp, colors.primary), MtShapes.full))
                    }
                }
            }
        }
        if (state.isEdit) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("В архиве", style = MonetaTheme.typography.bodyLarge, color = colors.onSurface, modifier = Modifier.weight(1f))
                Switch(checked = form.archived, onCheckedChange = viewModel::setArchived)
            }
            if (form.archived && state.recurringCount > 0) {
                Text(
                    recurringArchiveWarning(state.recurringCount),
                    style = MonetaTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        if (showSaveButton) MtButton("Сохранить", viewModel::save, Modifier.fillMaxWidth())
    }
}

@Composable
private fun ParentField(state: CategoryEditorState.Ready, viewModel: CategoryEditorViewModel) {
    val colors = MonetaTheme.colors
    if (state.hasChildren) {
        Text(
            "У категории есть подкатегории — она может быть только верхнего уровня",
            style = MonetaTheme.typography.bodySmall,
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
            Text("Родитель", style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            if (current != null) {
                val visual = categoryVisualOf(current, emptyMap())
                CategoryAvatar(visual.icon, visual.color, size = 24.dp, iconSize = 16.dp)
            }
            Text(
                current?.name ?: "Без родителя",
                style = MonetaTheme.typography.bodyLarge,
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
private fun Section(title: String, hint: String? = null, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.space2)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MonetaTheme.typography.labelLarge, color = MonetaTheme.colors.onSurfaceVariant)
            if (hint != null) Text(hint, style = MonetaTheme.typography.bodySmall, color = MonetaTheme.colors.onSurfaceVariant)
        }
        content()
    }
}

/** What archiving leaves behind: recurring operations of the category keep showing up in the budget as expected. */
internal fun recurringArchiveWarning(count: Int): String =
    "По категории $count ${ruPlural(count, "регулярная", "регулярные", "регулярных")} — они останутся в бюджете как ожидаемые. Остановите их в «Регулярных»."
