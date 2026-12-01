package app.moneytracker.feature.operations.feed

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.SwipeToDismissBoxDefaults
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.moneytracker.core.designsystem.component.ListHeader
import app.moneytracker.core.designsystem.component.MtFilterChip
import app.moneytracker.core.designsystem.component.OperationRow
import app.moneytracker.core.designsystem.component.PlannedOperationRow
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.core.model.tag.TagId
import app.moneytracker.core.navigation.Navigator
import app.moneytracker.core.navigation.OperationEditorRoute
import kotlinx.datetime.YearMonth
import org.koin.compose.viewmodel.koinViewModel

private const val LOAD_AHEAD_ITEMS = 20

@Composable
internal fun FeedRoute(navigator: Navigator) {
    val viewModel = koinViewModel<OperationsFeedViewModel>()
    val state by viewModel.state.collectAsState()
    FeedScreen(
        state = state,
        onOpen = { navigator.navigateTo(OperationEditorRoute(it.value.toString())) },
        onMonth = viewModel::setMonth,
        onAccount = viewModel::setAccount,
        onCategory = viewModel::setCategory,
        onTag = viewModel::setTag,
        onLoadMore = viewModel::loadMore,
        onDelete = viewModel::delete,
    )
}

@Composable
private fun FeedScreen(
    state: FeedUiState,
    onOpen: (OperationId) -> Unit,
    onMonth: (YearMonth?) -> Unit,
    onAccount: (AccountId?) -> Unit,
    onCategory: (CategoryId?) -> Unit,
    onTag: (TagId?) -> Unit,
    onLoadMore: () -> Unit,
    onDelete: (OperationId) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = Spacing.space4), contentAlignment = Alignment.CenterStart) {
            Text("Операции", style = MoneyTrackerTheme.typography.headlineSmall, color = MoneyTrackerTheme.colors.onSurface)
        }
        when (state) {
            FeedUiState.Loading -> Unit
            is FeedUiState.Content -> {
                FilterChips(state, onMonth, onAccount, onCategory, onTag)
                FeedList(state, onOpen, onLoadMore, onDelete)
            }
        }
    }
}

@Composable
private fun FilterChips(
    state: FeedUiState.Content,
    onMonth: (YearMonth?) -> Unit,
    onAccount: (AccountId?) -> Unit,
    onCategory: (CategoryId?) -> Unit,
    onTag: (TagId?) -> Unit,
) {
    val filter = state.filter
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.space4, vertical = Spacing.space1),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space1),
    ) {
        FilterChip(state.chips.month, filter.month != null, state.menus.months, "Всё время", onMonth)
        FilterChip(state.chips.account, filter.accountId != null, state.menus.accounts, "Все счета", onAccount)
        FilterChip(state.chips.category, filter.categoryId != null, state.menus.categories, "Все категории", onCategory)
        FilterChip(state.chips.tag, filter.tagId != null, state.menus.tags, "Все метки", onTag)
    }
}

@Composable
private fun <T : Any> FilterChip(
    label: String,
    selected: Boolean,
    items: List<FilterItem<T>>,
    resetLabel: String?,
    onPick: (T?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        MtFilterChip(label = label, selected = selected, onClick = { expanded = true }, dropdown = true, compact = true)
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (resetLabel != null) {
                DropdownMenuItem(text = { Text(resetLabel) }, onClick = { expanded = false; onPick(null) })
            }
            items.forEach { item ->
                DropdownMenuItem(
                    text = { Text(item.label, modifier = Modifier.padding(start = if (item.indented) Spacing.space4 else 0.dp)) },
                    onClick = { expanded = false; onPick(item.value) },
                )
            }
        }
    }
}

@Composable
private fun FeedList(state: FeedUiState.Content, onOpen: (OperationId) -> Unit, onLoadMore: () -> Unit, onDelete: (OperationId) -> Unit) {
    val planned = state.planned
    if (state.isEmpty && planned == null) {
        EmptyFeed(state.emptyTitle)
        return
    }
    // A new filter starts from the top, with its own first page.
    val listState = remember(state.filter) { LazyListState() }
    val hasMore by rememberUpdatedState(state.hasMore)
    LaunchedEffect(listState) {
        // Once per list length: the next page arrives, the list grows, and the end has to come near again.
        snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            if (last >= info.totalItemsCount - LOAD_AHEAD_ITEMS) info.totalItemsCount else -1
        }
            .distinctUntilChanged()
            .filter { it >= 0 && hasMore }
            .collect { onLoadMore() }
    }
    LazyColumn(Modifier.fillMaxSize(), state = listState) {
        if (planned != null) {
            item(key = "planned-header") {
                ListHeader(title = planned.title, planned = true, trailing = planned.total)
            }
            items(planned.rows, key = { "planned-${it.id}" }) { item ->
                val operationId = item.operationId
                // Recurring rows get their actions with recurring operations (3.1); until then they only show.
                SwipeToDelete(enabled = operationId != null, onDelete = { if (operationId != null) onDelete(operationId) }) {
                    PlannedOperationRow(
                        title = item.title,
                        subtitle = item.subtitle,
                        icon = item.icon,
                        badge = item.badge,
                        amount = item.amount,
                        onClick = { if (operationId != null) onOpen(operationId) },
                        onSkip = null,
                        onPost = null,
                        amountKind = item.amountKind,
                    )
                }
            }
        }
        state.days.forEach { day ->
            item(key = "day-${day.header}") { ListHeader(title = day.header) }
            items(day.rows, key = { it.operationId.value.toString() }) { row ->
                SwipeToDelete(enabled = true, onDelete = { onDelete(row.operationId) }) {
                    OperationRow(
                        title = row.title,
                        subtitle = row.subtitle,
                        avatar = row.avatar,
                        amount = row.amount,
                        amountKind = row.amountKind,
                        onClick = { onOpen(row.operationId) },
                        secondaryAmount = row.secondary,
                        secondaryPrefix = row.secondaryPrefix,
                        subtitleIcon = row.subtitleIcon,
                        tags = row.tags,
                    )
                }
            }
        }
        item(key = "fab-space") { Spacer(Modifier.height(88.dp)) }
    }
}

/** Swipe to the left deletes the row (the snackbar «Вернуть» is shown by the app shell); [enabled] off — no swipe. */
@Composable
private fun SwipeToDelete(enabled: Boolean, onDelete: () -> Unit, content: @Composable () -> Unit) {
    if (!enabled) {
        content()
        return
    }
    val colors = MoneyTrackerTheme.colors
    val currentOnDelete by rememberUpdatedState(onDelete)
    // Not saved: a row that comes back after «Вернуть» is a new composition and starts settled.
    val threshold = SwipeToDismissBoxDefaults.positionalThreshold
    val swipeState = remember {
        SwipeToDismissBoxState(
            initialValue = SwipeToDismissBoxValue.Settled,
            positionalThreshold = threshold,
        )
    }
    SwipeToDismissBox(
        state = swipeState,
        onDismiss = { currentOnDelete() },
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            Row(
                Modifier.fillMaxSize().background(colors.errorContainer).padding(end = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MtIcon("delete", tint = colors.onErrorContainer)
                Text("Удалить", style = MoneyTrackerTheme.typography.labelLarge, color = colors.onErrorContainer)
            }
        },
    ) {
        Box(Modifier.background(colors.surface)) { content() }
    }
}

@Composable
private fun EmptyFeed(title: String) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = Spacing.space6),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            title,
            style = MoneyTrackerTheme.typography.titleMedium,
            color = MoneyTrackerTheme.colors.onSurface,
            textAlign = TextAlign.Center,
        )
        Text(
            "Нажмите +, чтобы добавить",
            modifier = Modifier.padding(top = Spacing.space1),
            style = MoneyTrackerTheme.typography.bodyMedium,
            color = MoneyTrackerTheme.colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
