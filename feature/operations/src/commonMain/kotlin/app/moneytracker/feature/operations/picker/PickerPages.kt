package app.moneytracker.feature.operations.picker

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.moneytracker.core.designsystem.component.ButtonVariant
import app.moneytracker.core.designsystem.component.CategoryAvatar
import app.moneytracker.core.designsystem.component.MtButton
import app.moneytracker.core.designsystem.component.MtTagChip
import app.moneytracker.core.designsystem.format.RuDates
import app.moneytracker.core.designsystem.format.ruPlural
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.mapping.categoryColorOf
import app.moneytracker.core.designsystem.mapping.iconOrFallback
import app.moneytracker.core.designsystem.mapping.tagColorOf
import app.moneytracker.core.designsystem.theme.CategoryColor
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.operation.OperationKind
import app.moneytracker.core.model.payee.PayeeId
import app.moneytracker.core.model.tag.TagId
import app.moneytracker.feature.operations.picker.logic.CategoryNode
import app.moneytracker.feature.operations.picker.logic.PayeeItem
import app.moneytracker.feature.operations.picker.logic.TagItem
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import kotlin.uuid.Uuid

internal enum class CategoryPickMode { Expense, Income, TransferOptional }

/** Result of the payee picker; [categoryId] is already chosen by the picker for the operation kind. */
internal data class PayeePick(val id: PayeeId, val name: String, val categoryId: CategoryId?)

private const val NO_CATEGORY_TITLE = "Без категории"

/** Heading of expense categories offered for an income: the money returns to that envelope (P8). */
private const val REFUND_HEADING = "Возврат в конверт"

private fun LazyListScope.categoryNodeItems(
    keyPrefix: String,
    nodes: List<CategoryNode>,
    expanded: Set<CategoryId>,
    selected: CategoryId?,
    onPick: (CategoryId?) -> Unit,
    onToggle: (CategoryId) -> Unit,
) {
    items(nodes, key = { "$keyPrefix-${it.parent.id.value}" }) { node ->
        val isOpen = node.expanded || node.parent.id in expanded
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            PickRow(
                onClick = { onPick(node.parent.id) },
                leading = { CategoryDot(node.parent) },
                title = node.parent.name,
                subtitle = node.subtitle,
                checked = selected == node.parent.id,
                modifier = Modifier.weight(1f),
            )
            if (node.children.isNotEmpty()) {
                IconTap(
                    icon = if (isOpen) "expand_less" else "expand_more",
                    description = "Подкатегории ${node.parent.name}",
                    onClick = { onToggle(node.parent.id) },
                )
            }
        }
        if (isOpen) node.children.forEach { child -> ChildRow(child, selected == child.id) { onPick(child.id) } }
    }
}

@Composable
internal fun CategoryAllPage(
    mode: CategoryPickMode,
    selected: CategoryId?,
    onPick: (CategoryId?) -> Unit,
    onBack: () -> Unit,
    onOpenCategories: () -> Unit,
) {
    val key = rememberSaveable { Uuid.random().toString() }
    val viewModel = koinViewModel<CategoryAllViewModel>(key = key, parameters = { parametersOf(mode) })
    val state by viewModel.state.collectAsState()
    val colors = MoneyTrackerTheme.colors
    val placeholder = if (mode == CategoryPickMode.Income) "Категория дохода" else "Категория расхода"
    Column(Modifier.fillMaxSize().background(colors.surface)) {
        SearchHeader(state.query, viewModel::setQuery, placeholder, onBack)
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            if (mode == CategoryPickMode.TransferOptional && state.query.isBlank()) {
                item(key = "none") {
                    PickRow(
                        onClick = { onPick(null) },
                        leading = { IconCircle("block") },
                        title = NO_CATEGORY_TITLE,
                        checked = selected == null,
                    )
                }
            }
            categoryNodeItems("main", state.nodes, state.expanded, selected, onPick, viewModel::toggle)
            if (state.refundNodes.isNotEmpty()) {
                item(key = "refund-heading") { SectionTitle(REFUND_HEADING) }
                categoryNodeItems("refund", state.refundNodes, state.expanded, selected, onPick, viewModel::toggle)
            }
            if (state.nodes.isEmpty() && state.refundNodes.isEmpty() && !state.isLoading) {
                item(key = "empty") { EmptyText("Ничего не найдено") }
            }
        }
        Row(
            Modifier.fillMaxWidth().height(56.dp).clickable(role = Role.Button, onClick = onOpenCategories).padding(horizontal = Spacing.space4),
            horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MtIcon("add", tint = colors.primary)
            Text("Новая категория", style = MoneyTrackerTheme.typography.labelLarge, color = colors.primary)
        }
    }
}

@Composable
private fun ChildRow(category: Category, checked: Boolean, onClick: () -> Unit) {
    val colors = MoneyTrackerTheme.colors
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(start = 36.dp)) {
        Box(Modifier.width(1.dp).fillMaxHeight().background(colors.outlineVariant))
        Row(
            Modifier.weight(1f).heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = Spacing.space4),
            horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                category.name,
                style = MoneyTrackerTheme.typography.bodyLarge,
                fontWeight = if (checked) FontWeight.Bold else null,
                color = colors.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (checked) MtIcon("check", tint = colors.primary)
        }
    }
}

@Composable
internal fun PayeePickerPage(
    kind: OperationKind,
    hasPayee: Boolean,
    onPick: (PayeePick) -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit,
) {
    val key = rememberSaveable { Uuid.random().toString() }
    val viewModel = koinViewModel<PayeePickerViewModel>(key = key, parameters = { parametersOf(kind) })
    val state by viewModel.state.collectAsState()
    val colors = MoneyTrackerTheme.colors
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
    Column(Modifier.fillMaxSize().background(colors.surface)) {
        SearchHeader(
            value = state.query,
            onValueChange = viewModel::setQuery,
            placeholder = "Получатель",
            onBack = onBack,
            onClear = if (state.query.isNotEmpty()) ({ viewModel.setQuery("") }) else null,
        )
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            if (hasPayee && state.query.isBlank()) {
                item(key = "clear") {
                    PickRow(onClick = onClear, leading = { IconCircle("backspace") }, title = "Убрать получателя")
                }
            }
            state.createName?.let { name ->
                item(key = "create") {
                    PickRow(
                        onClick = { scope.launch { viewModel.create(name)?.let(onPick) } },
                        leading = { IconCircle("add") },
                        title = "Создать «$name»",
                        subtitle = "новый получатель, категорию выберете на вводе",
                    )
                }
            }
            item(key = "heading") {
                SectionTitle(if (state.isSearch) "Найдено: ${state.items.size}" else "Недавние")
            }
            items(state.items, key = { it.id.value.toString() }) { item ->
                PayeeRow(item, state.today) { onPick(viewModel.pickOf(item)) }
            }
            if (state.items.isEmpty() && !state.isLoading) {
                item(key = "empty") { EmptyText(if (state.isSearch) "Ничего не найдено" else "Получателей пока нет") }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Spacing.space4, vertical = Spacing.space3),
            horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        ) {
            MtIcon("info", size = 18.dp, tint = colors.onSurfaceVariant)
            Text(
                "Получатель запоминает свою категорию: при выборе она подставится на экране ввода, её можно поменять.",
                style = MoneyTrackerTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        SnackbarHost(snackbar)
    }
}

@Composable
private fun PayeeRow(item: PayeeItem, today: kotlinx.datetime.LocalDate?, onClick: () -> Unit) {
    val colors = MoneyTrackerTheme.colors
    val operations = "${item.count} ${ruPlural(item.count, "операция", "операции", "операций")}"
    val subtitle = when {
        item.count == 0 -> "нет операций"
        item.category != null -> "подставит «${item.category.name}» · $operations"
        else -> operations
    }
    PickRow(
        onClick = onClick,
        leading = {
            val category = item.category
            if (category != null) {
                CategoryAvatar(iconOrFallback(category.icon), categoryColorOf(category.color, category.id))
            } else {
                CategoryAvatar("storefront", CategoryColor.Graphite)
            }
        },
        title = item.name,
        subtitle = subtitle,
        trailing = {
            val last = item.last
            if (last != null && today != null) {
                Text(RuDates.shortDate(last, today), style = MoneyTrackerTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagPickerPage(initial: Set<TagId>, onDone: (Set<TagId>) -> Unit, onBack: () -> Unit) {
    val key = rememberSaveable { Uuid.random().toString() }
    val viewModel = koinViewModel<TagPickerViewModel>(key = key, parameters = { parametersOf(initial) })
    val state by viewModel.state.collectAsState()
    val colors = MoneyTrackerTheme.colors
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
    Column(Modifier.fillMaxSize().background(colors.surface)) {
        SearchHeader(state.query, viewModel::setQuery, "Найти или создать метку", onBack)
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            if (state.selected.isNotEmpty()) {
                item(key = "selected") {
                    Column(Modifier.padding(horizontal = Spacing.space4), verticalArrangement = Arrangement.spacedBy(Spacing.space2)) {
                        Text("Выбрано · ${state.selected.size}", style = MoneyTrackerTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalArrangement = Arrangement.spacedBy(Spacing.space2)) {
                            state.selected.forEach { tag -> SelectedTag(tag) { viewModel.toggle(tag.id) } }
                        }
                    }
                }
            }
            state.createName?.let { name ->
                item(key = "create") {
                    PickRow(
                        onClick = { scope.launch { viewModel.create(name) } },
                        leading = { IconCircle("add") },
                        title = "Создать метку «$name»",
                        subtitle = "цвет выберется автоматически",
                    )
                }
            }
            items(state.items, key = { it.id.value.toString() }) { tag ->
                val checked = tag.id in state.selectedIds
                PickRow(
                    onClick = { viewModel.toggle(tag.id) },
                    leading = { MtTagChip(tag.name, tagColorOf(tag.id)) },
                    title = null,
                    subtitle = "${tag.count} ${ruPlural(tag.count, "операция", "операции", "операций")}",
                    trailing = {
                        MtIcon(
                            if (checked) "check_box" else "check_box_outline_blank",
                            tint = if (checked) colors.primary else colors.onSurfaceVariant,
                        )
                    },
                )
            }
            if (state.items.isEmpty() && state.createName == null && !state.isLoading) {
                item(key = "empty") { EmptyText(if (state.query.isBlank()) "Меток пока нет — введите название, чтобы создать" else "Ничего не найдено") }
            }
        }
        SnackbarHost(snackbar)
        MtButton(
            text = "Готово",
            onClick = { onDone(viewModel.result()) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.space4, vertical = Spacing.space3),
            variant = ButtonVariant.Filled,
        )
    }
}

@Composable
private fun SelectedTag(tag: TagItem, onRemove: () -> Unit) {
    Row(
        Modifier.clickable(role = Role.Button, onClick = onRemove).semantics { contentDescription = "Убрать метку ${tag.name}" },
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtTagChip(tag.name, tagColorOf(tag.id))
        MtIcon("close", size = 16.dp, tint = MoneyTrackerTheme.colors.onSurfaceVariant)
    }
}

@Composable
private fun SearchHeader(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    onBack: () -> Unit,
    onClear: (() -> Unit)? = null,
) {
    val colors = MoneyTrackerTheme.colors
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(
        Modifier.fillMaxWidth().height(64.dp).padding(end = Spacing.space4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTap("arrow_back", "Назад", onBack)
        Row(
            Modifier.weight(1f).height(44.dp).clip(CircleShape).background(colors.surfaceContainerHigh).padding(start = Spacing.space4, end = Spacing.space1),
            horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MtIcon("search", size = 20.dp, tint = colors.onSurfaceVariant)
            Box(Modifier.weight(1f)) {
                if (value.isEmpty()) {
                    Text(placeholder, style = MoneyTrackerTheme.typography.bodyLarge, color = colors.onSurfaceVariant, maxLines = 1)
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = MoneyTrackerTheme.typography.bodyLarge.copy(color = colors.onSurface),
                    cursorBrush = SolidColor(colors.primary),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = placeholder },
                )
            }
            if (onClear != null) IconTap("close", "Очистить", onClear, size = 36.dp)
        }
    }
}

@Composable
private fun IconTap(icon: String, description: String, onClick: () -> Unit, size: androidx.compose.ui.unit.Dp = 48.dp) {
    Box(
        Modifier.size(size).clip(CircleShape).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        MtIcon(icon, contentDescription = description, tint = MoneyTrackerTheme.colors.onSurfaceVariant)
    }
}

@Composable
private fun PickRow(
    onClick: () -> Unit,
    leading: @Composable () -> Unit,
    title: String?,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    checked: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = MoneyTrackerTheme.colors
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = Spacing.space4, vertical = Spacing.space2),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Column(Modifier.weight(1f)) {
            if (title != null) {
                Text(title, style = MoneyTrackerTheme.typography.bodyLarge, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (subtitle != null) {
                Text(subtitle, style = MoneyTrackerTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing?.invoke()
        if (checked) MtIcon("check", tint = colors.primary)
    }
}

@Composable
private fun CategoryDot(category: Category) {
    CategoryAvatar(iconOrFallback(category.icon), categoryColorOf(category.color, category.id))
}

@Composable
private fun IconCircle(icon: String) {
    CategoryAvatar(icon, CategoryColor.Graphite)
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MoneyTrackerTheme.typography.titleSmall,
        color = MoneyTrackerTheme.colors.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Spacing.space4, vertical = Spacing.space2),
    )
}

@Composable
private fun EmptyText(text: String) {
    Text(
        text,
        style = MoneyTrackerTheme.typography.bodyMedium,
        color = MoneyTrackerTheme.colors.onSurfaceVariant,
        modifier = Modifier.padding(Spacing.space4),
    )
}
