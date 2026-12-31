package app.moneta.feature.operations.uncategorized

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.ListHeader
import app.moneta.core.designsystem.component.MtAdaptiveSheet
import app.moneta.core.designsystem.component.MtSkeleton
import app.moneta.core.designsystem.component.OperationAvatar
import app.moneta.core.designsystem.component.SheetWideStyle
import app.moneta.core.designsystem.component.SkeletonKind
import app.moneta.core.designsystem.content.MtEmpty
import app.moneta.core.designsystem.content.OperationRowContent
import app.moneta.core.designsystem.content.OperationRowUi
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.text.Words
import app.moneta.core.designsystem.text.countLabel
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.operation.OperationId
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.OperationEditorRoute
import app.moneta.feature.operations.feed.SearchField
import app.moneta.feature.operations.feed.isStacked
import app.moneta.feature.operations.picker.CategoryAllViewModel
import app.moneta.feature.operations.picker.CategoryPickMode
import app.moneta.feature.operations.picker.categoryNodeItems
import app.moneta.feature.operations.table.OperationEdits
import app.moneta.feature.operations.table.logic.FieldEdit
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import kotlin.uuid.Uuid

/** «Разнести»: the badge of a feed row whose spending waits for a category. */
internal const val TODO_BADGE = "разнести"

/** [chooseFirst] — the desktop preview opens the sheet of the categories for the first row. */
@Composable
internal fun UncategorizedDestination(navigator: Navigator, chooseFirst: Boolean = false) {
    val viewModel = koinViewModel<UncategorizedViewModel>()
    val state by viewModel.state.collectAsState()
    val edits = koinInject<OperationEdits>()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(edits) { edits.messages.collect { launch { snackbar.showSnackbar(it) } } }
    var choosing by rememberSaveable { mutableStateOf<String?>(null) }
    if (chooseFirst) {
        LaunchedEffect(state.loaded) { choosing = state.days.firstOrNull()?.rows?.firstOrNull()?.operationId?.value?.toString() }
    }
    Box(Modifier.fillMaxSize()) {
        UncategorizedScreen(
            state = state,
            onBack = navigator::navigateBack,
            onOpen = { navigator.navigateTo(OperationEditorRoute(it.value.toString())) },
            onChoose = { choosing = it.value.toString() },
        )
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
    choosing?.let { operation ->
        CategorySheet(
            onPick = {
                edits.apply(OperationId(Uuid.parse(operation)), FieldEdit.SetCategory(it), onPhone = true)
                choosing = null
            },
            onDismiss = { choosing = null },
        )
    }
}

/** The list to sort out: a tap chooses the category, a held row opens the operation; a sorted one leaves the list. */
@Composable
private fun UncategorizedScreen(
    state: UncategorizedUiState,
    onBack: () -> Unit,
    onOpen: (OperationId) -> Unit,
    onChoose: (OperationId) -> Unit,
) {
    val colors = MonetaTheme.colors
    Column(Modifier.fillMaxSize().background(colors.surface)) {
        Row(
            Modifier.fillMaxWidth().height(64.dp).padding(start = Spacing.space1, end = Spacing.space4),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.space1),
        ) {
            IconButton(onClick = onBack) { MtIcon("arrow_back", tint = colors.onSurface, contentDescription = "Назад") }
            Text(
                if (state.count > 0) countLabel(Words.NO_CATEGORY, state.count) else Words.NO_CATEGORY,
                style = MonetaTheme.typography.titleLarge,
                color = colors.onSurface,
            )
        }
        when {
            !state.loaded -> MtSkeleton(SkeletonKind.Rows)
            state.days.isEmpty() -> MtEmpty("check_circle", "Всё разобрано", Modifier.fillMaxSize())
            else -> {
                val stacked = isStacked()
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Spacing.space6)) {
                    state.days.forEach { day ->
                        item(key = "day-${day.title}") { ListHeader(title = day.title, trailing = day.total, stacked = stacked) }
                        items(day.rows, key = { "op-${it.operationId.value}" }) { row ->
                            SortRow(row, stacked, onChoose = { onChoose(row.operationId) }, onOpen = { onOpen(row.operationId) })
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SortRow(row: UncategorizedRow, stacked: Boolean, onChoose: () -> Unit, onOpen: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .combinedClickable(
                onClickLabel = "Выбрать категорию",
                onLongClickLabel = "Открыть операцию",
                onLongClick = onOpen,
                onClick = onChoose,
            )
            .padding(horizontal = Spacing.space4, vertical = Spacing.space2),
        contentAlignment = Alignment.CenterStart,
    ) {
        OperationRowContent(
            OperationRowUi(
                title = row.title,
                subtitle = row.subtitle,
                avatar = OperationAvatar.Category(MtIcons.UNCATEGORIZED, CategoryColor.Graphite),
                amount = row.amount,
                amountKind = AmountKind.Expense,
                todo = TODO_BADGE,
            ),
            stacked,
        )
    }
}

/** The categories of the entry form, for one operation of the list. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategorySheet(onPick: (CategoryId) -> Unit, onDismiss: () -> Unit) {
    MtAdaptiveSheet(onDismissRequest = onDismiss, wideStyle = SheetWideStyle.SidePanel) {
        val key = rememberSaveable { Uuid.random().toString() }
        val viewModel = koinViewModel<CategoryAllViewModel>(key = key, parameters = { parametersOf(CategoryPickMode.Expense) })
        val state by viewModel.state.collectAsState()
        Text(
            "Категория",
            modifier = Modifier.padding(horizontal = Spacing.space4, vertical = Spacing.space2),
            style = MonetaTheme.roles.nav,
            color = MonetaTheme.colors.onSurface,
        )
        SearchField(state.query, viewModel::setQuery, "Найти", Modifier.padding(horizontal = Spacing.space4, vertical = Spacing.space1))
        LazyColumn(Modifier.fillMaxWidth()) {
            categoryNodeItems("main", state.nodes, state.expanded, selected = null, onPick = { it?.let(onPick) }, onToggle = viewModel::toggle)
            if (state.nodes.isEmpty() && !state.isLoading) {
                item(key = "empty") {
                    Text(
                        "Ничего не найдено",
                        modifier = Modifier.padding(Spacing.space4),
                        style = MonetaTheme.typography.bodyMedium,
                        color = MonetaTheme.colors.onSurfaceVariant,
                    )
                }
            }
            item(key = "bottom") { Spacer(Modifier.height(Spacing.space6)) }
        }
    }
}
