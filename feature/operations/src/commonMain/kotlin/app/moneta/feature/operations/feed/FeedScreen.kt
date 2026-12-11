package app.moneta.feature.operations.feed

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
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.SwipeToDismissBoxDefaults
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.DialogSystemBars
import app.moneta.core.designsystem.component.ListHeader
import app.moneta.core.designsystem.component.MtFilterChip
import app.moneta.core.designsystem.component.OperationRow
import app.moneta.core.designsystem.component.PlannedOperationRow
import app.moneta.core.designsystem.component.PlannedSheetContent
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.SyncButtonState
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.tag.TagId
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.UncategorizedRoute
import app.moneta.core.designsystem.component.BudgetAlertRow
import app.moneta.core.designsystem.component.BudgetAlertTone
import app.moneta.core.designsystem.format.uncategorizedTitle
import app.moneta.feature.operations.uncategorized.TODO_BADGE
import app.moneta.feature.operations.uncategorized.UncategorizedUiState
import app.moneta.feature.operations.uncategorized.UncategorizedViewModel
import app.moneta.core.navigation.OperationEditorRoute
import app.moneta.core.navigation.RecurringFormRoute
import app.moneta.core.navigation.RecurringRoute
import app.moneta.core.navigation.SyncRoute
import kotlinx.coroutines.launch
import kotlinx.datetime.YearMonth
import org.koin.compose.viewmodel.koinViewModel

private const val LOAD_AHEAD_ITEMS = 20

/** Above the «+» of the shell; the snackbar of a deleted operation lies under it. */
private val SNACKBAR_BOTTOM = 88.dp

/** How the desktop preview opens the feed: scrolled to the very top, or with the sheet of a rule open. */
internal data class FeedStart(val atTop: Boolean = false, val sheetOfRule: RecurringOperationId? = null)

@Composable
internal fun FeedRoute(navigator: Navigator, start: FeedStart = FeedStart()) {
    val viewModel = koinViewModel<OperationsFeedViewModel>()
    val state by viewModel.state.collectAsState()
    val uncategorized by koinViewModel<UncategorizedViewModel>().state.collectAsState()
    val syncViewModel = koinViewModel<SyncButtonViewModel>()
    val syncState by syncViewModel.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(syncViewModel) {
        syncViewModel.events.collect { event ->
            when (event) {
                // A snackbar suspends until it closes; the host queues them, so the collector must not wait.
                is SyncButtonEvent.Received -> launch { snackbar.showSnackbar(receivedText(event.count)) }
                is SyncButtonEvent.Failed -> launch {
                    val result = snackbar.showSnackbar(event.message, actionLabel = "Подробнее", duration = SnackbarDuration.Long)
                    if (result == SnackbarResult.ActionPerformed) navigator.navigateTo(SyncRoute)
                }
                SyncButtonEvent.OpenSync -> navigator.navigateTo(SyncRoute)
            }
        }
    }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is FeedEvent.Skipped -> {
                    val result = snackbar.showSnackbar("Пропущено", actionLabel = "Вернуть", duration = SnackbarDuration.Short)
                    if (result == SnackbarResult.ActionPerformed) viewModel.unskip(event.key)
                }
                is FeedEvent.Message -> snackbar.showSnackbar(event.text)
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        FeedScreen(
            state = state,
            start = start,
            sync = syncState,
            onSync = syncViewModel::onTap,
            onOpen = { navigator.navigateTo(OperationEditorRoute(it.value.toString())) },
            onMonth = viewModel::setMonth,
            onAccount = viewModel::setAccount,
            onCategory = viewModel::setCategory,
            onTag = viewModel::setTag,
            onLoadMore = viewModel::loadMore,
            onDelete = viewModel::delete,
            onRecurringList = { navigator.navigateTo(RecurringRoute) },
            uncategorized = uncategorized,
            onOpenUncategorized = { navigator.navigateTo(UncategorizedRoute) },
            onPost = {
                navigator.navigateTo(
                    OperationEditorRoute(recurringId = it.recurringOperationId.value.toString(), occurrenceDate = it.date.toString()),
                )
            },
            onSkip = viewModel::skip,
            onRule = { navigator.navigateTo(RecurringFormRoute(recurringId = it.recurringOperationId.value.toString())) },
            onEdit = {
                navigator.navigateTo(
                    OperationEditorRoute(
                        recurringId = it.recurringOperationId.value.toString(),
                        occurrenceDate = it.date.toString(),
                        editPlanned = true,
                    ),
                )
            },
        )
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = SNACKBAR_BOTTOM)) {
            val colors = MonetaTheme.colors
            Snackbar(
                it,
                Modifier.padding(horizontal = 12.dp),
                shape = MtShapes.xs,
                containerColor = colors.inverseSurface,
                contentColor = colors.inverseOnSurface,
                actionColor = colors.inversePrimary,
            )
        }
    }
}

@Composable
private fun FeedScreen(
    state: FeedUiState,
    start: FeedStart,
    sync: SyncButtonState?,
    onSync: () -> Unit,
    onOpen: (OperationId) -> Unit,
    onMonth: (YearMonth?) -> Unit,
    onAccount: (AccountId?) -> Unit,
    onCategory: (CategoryId?) -> Unit,
    onTag: (TagId?) -> Unit,
    onLoadMore: () -> Unit,
    onDelete: (OperationId) -> Unit,
    onRecurringList: () -> Unit,
    uncategorized: UncategorizedUiState,
    onOpenUncategorized: () -> Unit,
    onPost: (OccurrenceKey) -> Unit,
    onSkip: (OccurrenceKey) -> Unit,
    onRule: (OccurrenceKey) -> Unit,
    onEdit: (OccurrenceKey) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().height(64.dp).padding(start = Spacing.space4, end = Spacing.space1),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Операции",
                style = MonetaTheme.typography.headlineSmall,
                color = MonetaTheme.colors.onSurface,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onRecurringList, modifier = Modifier.semantics { contentDescription = "Регулярные операции" }) {
                MtIcon("event_repeat", tint = MonetaTheme.colors.onSurfaceVariant)
            }
            if (sync != null) SyncButton(sync, onSync)
        }
        when (state) {
            FeedUiState.Loading -> Unit
            is FeedUiState.Content -> {
                uncategorized.total?.let { total ->
                    BudgetAlertRow(
                        title = "${uncategorizedTitle(uncategorized.count, total)} — разобрать",
                        tone = BudgetAlertTone.Todo,
                        onClick = onOpenUncategorized,
                        modifier = Modifier.padding(start = Spacing.space4, end = Spacing.space4, bottom = Spacing.space2),
                    )
                }
                FilterChips(state, onMonth, onAccount, onCategory, onTag)
                FeedList(state, start, uncategorized.ids, onOpen, onLoadMore, onDelete, onPost, onSkip, onRule, onEdit)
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FeedList(
    state: FeedUiState.Content,
    start: FeedStart,
    /** Operations waiting for a category (8.6): their rows carry the «разнести» badge. */
    todo: Set<OperationId>,
    onOpen: (OperationId) -> Unit,
    onLoadMore: () -> Unit,
    onDelete: (OperationId) -> Unit,
    onPost: (OccurrenceKey) -> Unit,
    onSkip: (OccurrenceKey) -> Unit,
    onRule: (OccurrenceKey) -> Unit,
    onEdit: (OccurrenceKey) -> Unit,
) {
    if (state.isEmpty) {
        EmptyFeed(state.emptyTitle)
        return
    }
    val items = state.timeline.items
    // A new filter starts from the anchor, with its own first page.
    val listState = remember(state.filter) { LazyListState(firstVisibleItemIndex = if (start.atTop) 0 else state.timeline.anchorIndex) }
    val hasMore by rememberUpdatedState(state.hasMore)
    val anchorIndex by rememberUpdatedState(state.timeline.anchorIndex)
    val scope = rememberCoroutineScope()
    var openedKey by remember {
        mutableStateOf(
            start.sheetOfRule?.let { id -> items.filterIsInstance<FeedItem.Recurring>().firstOrNull { it.row.key.recurringOperationId == id }?.key },
        )
    }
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
    val showToday by remember { derivedStateOf { anchorIndex > 0 && listState.firstVisibleItemIndex < anchorIndex } }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            items(items, key = { it.key }) { item ->
                when (item) {
                    is FeedItem.Header -> ListHeader(title = item.title)
                    is FeedItem.Anchor -> AnchorButton(item.title) { scope.launch { listState.animateScrollToItem(0) } }
                    is FeedItem.Recurring -> {
                        val row = item.row
                        PlannedOperationRow(
                            title = row.title,
                            subtitle = row.subtitle,
                            icon = row.icon,
                            badge = row.badge,
                            amount = row.amount,
                            onClick = { openedKey = item.key },
                            onSkip = if (row.actionable) ({ onSkip(row.key) }) else null,
                            onPost = if (row.actionable) ({ onPost(row.key) }) else null,
                            amountKind = row.amountKind,
                        )
                    }
                    is FeedItem.Future -> {
                        val row = item.row
                        SwipeToDelete(enabled = true, onDelete = { onDelete(row.operationId) }) {
                            PlannedOperationRow(
                                title = row.title,
                                subtitle = row.subtitle,
                                icon = row.icon,
                                badge = row.badge,
                                amount = row.amount,
                                onClick = { onOpen(row.operationId) },
                                onSkip = null,
                                onPost = null,
                                amountKind = row.amountKind,
                            )
                        }
                    }
                    is FeedItem.Operation -> {
                        val row = item.row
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
                                reconciled = row.reconciled,
                                todo = TODO_BADGE.takeIf { row.operationId in todo },
                            )
                        }
                    }
                }
            }
            item(key = "fab-space") { Spacer(Modifier.height(88.dp)) }
        }
        if (showToday) {
            TodayChip(Modifier.align(Alignment.BottomCenter).padding(bottom = Spacing.space4)) {
                scope.launch { listState.animateScrollToItem(anchorIndex) }
            }
        }
    }
    // The occurrence may be gone while its sheet is open (posted or skipped elsewhere): the sheet closes then.
    val opened = items.filterIsInstance<FeedItem.Recurring>().firstOrNull { it.key == openedKey }
    if (opened != null) {
        ModalBottomSheet(
            onDismissRequest = { openedKey = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MonetaTheme.colors.surfaceContainerLow,
            scrimColor = MonetaTheme.colors.scrim,
            shape = MtShapes.sheet,
            dragHandle = null,
        ) {
            DialogSystemBars()
            PlannedSheetContent(
                ui = opened.sheet,
                onPost = { openedKey = null; onPost(opened.row.key) },
                onSkip = { openedKey = null; onSkip(opened.row.key) },
                onRule = { openedKey = null; onRule(opened.row.key) },
                onEdit = { openedKey = null; onEdit(opened.row.key) },
            )
        }
    }
}

/** «Выше — запланированное до 31 декабря · 9»: scrolls to the top of the planned days. */
@Composable
private fun AnchorButton(title: String, onClick: () -> Unit) {
    val planned = MonetaTheme.extendedColors.planned
    Row(
        Modifier.fillMaxWidth().height(28.dp).clickable(onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space1, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon("expand_less", size = 18.dp, tint = planned)
        Text(title, style = MonetaTheme.typography.bodySmall, color = planned)
    }
}

/** The floating chip «К сегодня» while the list is scrolled into the planned days. */
@Composable
private fun TodayChip(modifier: Modifier, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    Surface(
        onClick = onClick,
        modifier = modifier.height(32.dp),
        shape = MtShapes.sm,
        color = colors.secondaryContainer,
        contentColor = colors.onSecondaryContainer,
        shadowElevation = 6.dp,
    ) {
        Row(
            Modifier.padding(horizontal = Spacing.space3),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MtIcon("arrow_downward", size = 18.dp, tint = colors.onSecondaryContainer)
            Text("К сегодня", style = MonetaTheme.typography.labelLarge, color = colors.onSecondaryContainer)
        }
    }
}

/** Swipe to the left deletes the row (the snackbar «Вернуть» is shown by the app shell); [enabled] off — no swipe. */
@Composable
private fun SwipeToDelete(enabled: Boolean, onDelete: () -> Unit, content: @Composable () -> Unit) {
    if (!enabled) {
        content()
        return
    }
    val colors = MonetaTheme.colors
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
                Text("Удалить", style = MonetaTheme.typography.labelLarge, color = colors.onErrorContainer)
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
            style = MonetaTheme.typography.titleMedium,
            color = MonetaTheme.colors.onSurface,
            textAlign = TextAlign.Center,
        )
        Text(
            "Нажмите +, чтобы добавить",
            modifier = Modifier.padding(top = Spacing.space1),
            style = MonetaTheme.typography.bodyMedium,
            color = MonetaTheme.colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
