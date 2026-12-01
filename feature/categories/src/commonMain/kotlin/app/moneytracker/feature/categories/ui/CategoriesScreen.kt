package app.moneytracker.feature.categories.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import app.moneytracker.core.designsystem.component.DialogSystemBars
import app.moneytracker.core.designsystem.component.ButtonVariant
import app.moneytracker.core.designsystem.component.CategoryAvatar
import app.moneytracker.core.designsystem.component.FabMenuItem
import app.moneytracker.core.designsystem.component.MtButton
import app.moneytracker.core.designsystem.component.MtFabMenu
import app.moneytracker.core.designsystem.component.MtSegmentedButton
import app.moneytracker.core.designsystem.component.MtTagChip
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.mapping.categoryColorOf
import app.moneytracker.core.designsystem.mapping.iconOrFallback
import app.moneytracker.core.designsystem.mapping.tagColorOf
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.MtShapes
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.core.model.tag.TagId
import app.moneytracker.feature.categories.logic.CategoriesTree
import app.moneytracker.feature.categories.logic.CategoryChild
import app.moneytracker.feature.categories.logic.CategoryGroup
import app.moneytracker.feature.categories.logic.CategorySegment
import app.moneytracker.feature.categories.state.CategoriesState
import app.moneytracker.feature.categories.state.CategoriesViewModel
import app.moneytracker.feature.categories.state.CategoryEditorState
import app.moneytracker.feature.categories.state.CategoryEditorViewModel
import app.moneytracker.feature.categories.state.TagEntry
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import kotlin.uuid.Uuid

private val segmentOptions = listOf("Расходы", "Доходы", "Метки")

/** Opened category form: a new category of [kind] with an optional [parent]. */
private data class SheetRequest(val parent: CategoryId?, val kind: CategoryKind)

/** [tag] `null` — creating a new tag. */
private data class TagDialogRequest(val tag: TagEntry?)

@Composable
internal fun CategoriesScreen(
    initialSegment: CategorySegment,
    onBack: () -> Unit,
    onOpenCategory: (CategoryId) -> Unit,
) {
    val viewModel = koinViewModel<CategoriesViewModel>(parameters = { parametersOf(initialSegment) })
    val state by viewModel.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var sheet by remember { mutableStateOf<SheetRequest?>(null) }
    var tagDialog by remember { mutableStateOf<TagDialogRequest?>(null) }
    var menuExpanded by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = menuExpanded,
        onBackCompleted = { menuExpanded = false },
    )
    val colors = MoneyTrackerTheme.colors
    Box(Modifier.fillMaxSize().background(colors.surface)) {
        Column(Modifier.fillMaxSize()) {
            ScreenHeader(
                title = "Категории и метки",
                onBack = onBack,
            )
            MtSegmentedButton(
                options = segmentOptions,
                selectedIndex = state.segment.ordinal,
                onSelect = { viewModel.setSegment(CategorySegment.entries[it]) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.space4),
            )
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = Spacing.space2)) {
                if (state.segment != CategorySegment.Tags) {
                    CategoryList(
                        state = state,
                        onToggle = viewModel::toggle,
                        onToggleArchive = viewModel::toggleArchive,
                        onOpen = onOpenCategory,
                        onAddChild = { parent -> sheet = SheetRequest(parent.id, parent.kind) },
                    )
                }
                TagsBlock(state.tags) { tagDialog = TagDialogRequest(it) }
                Spacer(Modifier.height(88.dp))
            }
        }
        MtFabMenu(
            expanded = menuExpanded,
            onExpandedChange = { menuExpanded = it },
            items = listOf(
                FabMenuItem("Метка", "sell") { tagDialog = TagDialogRequest(null) },
                FabMenuItem("Категория", "category") {
                    sheet = SheetRequest(null, if (state.segment == CategorySegment.Incomes) CategoryKind.INCOME else CategoryKind.EXPENSE)
                },
            ),
        )
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = 96.dp))
    }
    sheet?.let { request ->
        CategorySheet(request, onDismiss = { sheet = null })
    }
    tagDialog?.let { request ->
        TagDialog(
            request = request,
            onDismiss = { tagDialog = null },
            onSave = { name ->
                request.tag?.let { viewModel.renameTag(it.id, name) } ?: viewModel.createTag(name)
                tagDialog = null
            },
            onToggleArchived = { tag ->
                viewModel.setTagArchived(tag.id, !tag.archived)
                tagDialog = null
            },
            onDelete = { tag ->
                viewModel.deleteTag(tag.id)
                tagDialog = null
            },
        )
    }
}

@Composable
private fun CategoryList(
    state: CategoriesState,
    onToggle: (CategoryId) -> Unit,
    onToggleArchive: () -> Unit,
    onOpen: (CategoryId) -> Unit,
    onAddChild: (Category) -> Unit,
) {
    val colors = MoneyTrackerTheme.colors
    if (state.groups.isEmpty() && state.archived.isEmpty() && !state.isLoading) {
        Text("Категорий пока нет", Modifier.padding(Spacing.space4), color = colors.onSurfaceVariant, style = MoneyTrackerTheme.typography.bodyMedium)
    }
    state.groups.forEach { group ->
        val open = group.parent.id in state.expanded
        GroupRow(group, open, onToggle = { onToggle(group.parent.id) }, onOpen = { onOpen(group.parent.id) })
        if (open) {
            group.children.forEach { child -> ChildRow(child) { onOpen(child.category.id) } }
            Row(
                Modifier.padding(start = 36.dp).heightIn(min = 40.dp).clickable(role = Role.Button) { onAddChild(group.parent) }
                    .padding(horizontal = Spacing.space4),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
            ) {
                MtIcon("add", size = 18.dp, tint = colors.primary)
                Text("Подкатегория", style = MoneyTrackerTheme.typography.labelLarge, color = colors.primary)
            }
        }
    }
    if (state.archived.isNotEmpty()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onToggleArchive).padding(horizontal = Spacing.space4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Архив · ${state.archived.size}", style = MoneyTrackerTheme.typography.titleSmall, color = colors.onSurfaceVariant, modifier = Modifier.weight(1f))
            MtIcon(if (state.archiveOpen) "expand_less" else "expand_more", tint = colors.onSurfaceVariant)
        }
        if (state.archiveOpen) state.archived.forEach { ChildRow(it) { onOpen(it.category.id) } }
    }
}

@Composable
private fun GroupRow(group: CategoryGroup, open: Boolean, onToggle: () -> Unit, onOpen: () -> Unit) {
    val colors = MoneyTrackerTheme.colors
    val parent = group.parent
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).clickable(role = Role.Button, onClick = onOpen).padding(horizontal = Spacing.space4, vertical = Spacing.space2),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        ) {
            CategoryAvatar(iconOrFallback(parent.icon), categoryColorOf(parent.color, parent.id))
            Column {
                Text(parent.name, style = MoneyTrackerTheme.typography.titleMedium, color = colors.onSurface, maxLines = 1)
                Text(group.subtitle, style = MoneyTrackerTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1)
            }
        }
        Box(Modifier.size(48.dp).clickable(role = Role.Button, onClick = onToggle), contentAlignment = Alignment.Center) {
            MtIcon(if (open) "expand_less" else "expand_more", contentDescription = "Подкатегории ${parent.name}", tint = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun ChildRow(child: CategoryChild, onClick: () -> Unit) {
    val colors = MoneyTrackerTheme.colors
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(start = 36.dp)) {
        Box(Modifier.width(1.dp).fillMaxHeight().background(colors.outlineVariant))
        Row(
            Modifier.weight(1f).heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = Spacing.space4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(child.category.name, style = MoneyTrackerTheme.typography.bodyLarge, color = colors.onSurface, modifier = Modifier.weight(1f), maxLines = 1)
            Text(CategoriesTree.operationsText(child.operationCount), style = MoneyTrackerTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagsBlock(tags: List<TagEntry>, onOpen: (TagEntry) -> Unit) {
    val colors = MoneyTrackerTheme.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.space4, vertical = Spacing.space3), verticalArrangement = Arrangement.spacedBy(Spacing.space2)) {
        Text("Метки", style = MoneyTrackerTheme.typography.titleSmall, color = colors.onSurface)
        Text("в бюджете не участвуют", style = MoneyTrackerTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        if (tags.isEmpty()) {
            Text("Меток пока нет. Создайте метку кнопкой «+».", style = MoneyTrackerTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalArrangement = Arrangement.spacedBy(Spacing.space2)) {
            tags.forEach { tag ->
                MtTagChip(tag.name, tagColorOf(tag.id), Modifier.alpha(if (tag.archived) 0.5f else 1f), onClick = { onOpen(tag) })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategorySheet(request: SheetRequest, onDismiss: () -> Unit) {
    val key = remember(request) { Uuid.random().toString() }
    val viewModel = koinViewModel<CategoryEditorViewModel>(key = key, parameters = { parametersOf(null, request.parent, request.kind) })
    val state by viewModel.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(viewModel) { viewModel.closed.collect { onDismiss() } }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        scrimColor = MoneyTrackerTheme.colors.scrim,
        containerColor = MoneyTrackerTheme.colors.surfaceContainerLow,
        shape = MtShapes.sheet,
    ) {
        DialogSystemBars()
        Text(
            if (request.parent == null) "Новая категория" else "Новая подкатегория",
            style = MoneyTrackerTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = Spacing.space4, vertical = Spacing.space2),
        )
        val current = state
        if (current is CategoryEditorState.Ready) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                CategoryFormContent(current, viewModel)
                Box(Modifier.height(24.dp))
            }
        }
        SnackbarHost(snackbar)
    }
}

@Composable
private fun TagDialog(
    request: TagDialogRequest,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    onToggleArchived: (TagEntry) -> Unit,
    onDelete: (TagEntry) -> Unit,
) {
    val tag = request.tag
    var name by remember { mutableStateOf(tag?.name.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (tag == null) "Новая метка" else "Метка") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.space2)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Название") }, singleLine = true)
                if (tag == null) {
                    Text(
                        "Цвет метки подберётся сам.",
                        style = MoneyTrackerTheme.typography.bodySmall,
                        color = MoneyTrackerTheme.colors.onSurfaceVariant,
                    )
                }
                if (tag != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2)) {
                        MtButton(if (tag.archived) "Показать" else "Скрыть", { onToggleArchived(tag) }, variant = ButtonVariant.Text)
                        MtButton("Удалить", { onDelete(tag) }, variant = ButtonVariant.Text, contentColor = MoneyTrackerTheme.colors.error)
                    }
                }
            }
        },
        confirmButton = { MtButton(if (tag == null) "Создать" else "Сохранить", { onSave(name) }, variant = ButtonVariant.Text) },
        dismissButton = { MtButton("Отмена", onDismiss, variant = ButtonVariant.Text) },
    )
}
