package app.moneta.feature.operations.feed

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import app.moneta.core.designsystem.component.CategoryAvatar
import app.moneta.core.designsystem.component.dashedBorder
import app.moneta.core.designsystem.content.FoundContent
import app.moneta.core.designsystem.content.MtEmpty
import app.moneta.core.designsystem.content.OperationRowContent
import app.moneta.core.designsystem.content.OperationRowUi
import app.moneta.core.designsystem.content.PlannedRowContent
import app.moneta.core.designsystem.content.PlannedRowUiContent
import app.moneta.core.designsystem.content.content
import app.moneta.core.designsystem.mapping.CategoryVisual
import androidx.compose.foundation.horizontalScroll
import app.moneta.core.designsystem.text.SectionName
import app.moneta.core.designsystem.text.Words
import kotlinx.coroutines.flow.filter
import kotlin.math.abs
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.MtButton
import kotlinx.coroutines.delay
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.ListHeader
import app.moneta.core.designsystem.component.MtFilterChip
import app.moneta.core.designsystem.component.MtShortcuts
import app.moneta.core.designsystem.component.MtSkeleton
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
import app.moneta.core.designsystem.text.uncategorizedTitle
import app.moneta.feature.operations.uncategorized.TODO_BADGE
import app.moneta.feature.operations.uncategorized.UncategorizedUiState
import app.moneta.feature.operations.uncategorized.UncategorizedViewModel
import app.moneta.core.navigation.OperationEditorRoute
import app.moneta.core.navigation.RecurringFormRoute
import app.moneta.core.navigation.RecurringRoute
import app.moneta.core.navigation.SyncRoute
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import app.moneta.core.designsystem.component.MtAdaptiveSheet
import app.moneta.core.designsystem.component.LocalLeaveGuard
import app.moneta.core.designsystem.component.MtCardLayout
import app.moneta.core.designsystem.component.MtCardState
import app.moneta.core.designsystem.component.SkeletonKind
import app.moneta.core.designsystem.component.rememberMtCardState
import app.moneta.core.designsystem.component.SheetWideStyle
import app.moneta.core.designsystem.component.isWideLayout
import app.moneta.core.designsystem.component.LocalTouchInput
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.feature.operations.table.OperationsTable
import app.moneta.feature.operations.table.TableCard
import app.moneta.feature.operations.table.TableMenus
import app.moneta.feature.operations.table.TableUiState
import app.moneta.feature.operations.table.card.MonthSummaryCard
import app.moneta.feature.operations.table.card.SelectionCard
import app.moneta.feature.operations.table.TableHost
import app.moneta.feature.operations.table.line.LineStart
import app.moneta.feature.operations.table.line.rememberLineHost
import app.moneta.feature.operations.table.logic.SelectionSummary
import app.moneta.feature.operations.table.rememberTableHost
import kotlinx.datetime.YearMonth
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

private const val LOAD_AHEAD_ITEMS = 20
private const val SEARCH_DELAY_MILLIS = 250L
private const val FAB_SPACE_KEY = "fab-space"
private val FAB_SPACE = 88.dp

/** The host of the snackbars of the shell, where there is one. */
val LocalShellSnackbar = staticCompositionLocalOf<SnackbarHostState?> { null }

/** On a wide window «Вернуть» of the undo history stands at the right of it. */
private val WIDE_SNACKBAR_BOTTOM = 20.dp

/** The strip of the bar of the marked rows, under the table. */
private val BAR_STRIP = 64.dp

/** The entry form and its keypad are made for 360. */
private val FORM_CARD_WIDTH = 360.dp

/**
 * How the desktop preview opens the feed: scrolled to the very top, with the sheet of a rule open, searching [query],
 * with [detail] in the card of a wide window, with the rows of [marks] marked in its table or with the entry line open.
 */
internal data class FeedStart(
    val atTop: Boolean = false,
    val sheetOfRule: RecurringOperationId? = null,
    val query: String? = null,
    val detail: FeedDetail? = null,
    val marks: Set<String> = emptySet(),
    val line: LineStart? = null,
)

@Composable
internal fun FeedRoute(navigator: Navigator, start: FeedStart = FeedStart()) {
    val syncViewModel = koinViewModel<SyncButtonViewModel>()
    val shell = LocalShellSnackbar.current.takeUnless { isWideLayout() }
    val own = remember { SnackbarHostState() }
    // On a phone under the shell the messages share its host: a new one closes the one before it.
    val snackbar = shell ?: own
    LaunchedEffect(syncViewModel, snackbar) {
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
    val wide = isWideLayout()
    // The card of a wide window; on a narrow one its item is kept but not shown, and rows open by navigation.
    val detailText = rememberSaveable { mutableStateOf(start.detail?.encode()) }
    val card = rememberMtCardState(detailText)
    val requests = koinInject<FeedRequests>()
    val newPending by requests.newOperationPending.collectAsState()
    val host = if (wide) rememberTableHost(card, start.marks) else null
    val lines = host?.let { rememberLineHost(it) }
    val touch = LocalTouchInput.current
    LaunchedEffect(newPending, lines) {
        if (newPending == null) return@LaunchedEffect
        val way = requests.takeNewOperation() ?: return@LaunchedEffect
        when {
            lines == null -> navigator.navigateTo(OperationEditorRoute())
            touch || way == NewOperation.Form -> lines.openForm(again = requests::newOperation)
            else -> lines.ask()
        }
    }
    val categoryPending by requests.categoryPending.collectAsState()
    LaunchedEffect(categoryPending, host) {
        if (host == null || categoryPending == null) return@LaunchedEffect
        val asked = requests.takeCategory() ?: return@LaunchedEffect
        host.leaveField()
        // Over the table the card would hide the sums asked for.
        if (host.cardOverlays) card.close()
        host.model.showCategory(asked.categoryId, asked.month)
    }
    val barShown by requests.barShown.collectAsState()
    val table = host?.model?.state?.collectAsState()?.value
    if (host != null && lines != null) {
        LaunchedEffect(host) {
            start.query?.let(host.model::type)
            start.line?.let { launch { lines.preview(it) } }
            // The side panel changes the account by itself.
            launch { requests.account.collect { host.leaveField() } }
            launch { host.edits.added.collectLatest(host::showAdded) }
            host.edits.messages.collect { launch { snackbar.showSnackbar(it) } }
        }
        val asking = LocalLeaveGuard.current?.asking == true
        LaunchedEffect(host, card.shown) { host.onCardShown(card.shown) }
        LaunchedEffect(host, card.shown, asking) { host.follow(card.shown) }
    }
    MtCardLayout(
        state = card,
        minCardWidth = if (FeedDetail.decode(detailText.value).isForm) FORM_CARD_WIDTH else 0.dp,
        modifier = Modifier.background(MonetaTheme.colors.surface).onPreviewKeyEvent {
            host?.onAnyKey(it)
            lines?.onAnyKey(it) == true
        },
        main = {
            Box(Modifier.fillMaxSize()) {
                if (host != null && lines != null && table != null) {
                    OperationsTable(host, lines, table, onRecurring = { navigator.navigateTo(RecurringRoute) }, onNew = { requests.newOperation() })
                    TableMenus(host, table as? TableUiState.Content)
                    MtShortcuts { lines.onShortcut(it) || host.onShortcut(it) }
                } else {
                    PhoneFeed(navigator, start, syncViewModel, snackbar, card, FeedDetail.decode(detailText.value))
                }
                val bottom = when {
                    !wide -> Spacing.space4
                    barShown -> WIDE_SNACKBAR_BOTTOM + BAR_STRIP
                    else -> WIDE_SNACKBAR_BOTTOM
                }
                if (snackbar === own) FeedSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = bottom))
            }
        },
        card = { text ->
            if (host != null && lines != null) {
                val detail = FeedDetail.decode(text)
                // An open form stays, whatever is marked.
                val marked = if (detail.isForm) null else severalMarked(host)
                if (marked != null && table is TableUiState.Content) {
                    SelectionCard(marked, host, table)
                } else {
                    TableCard(detail, host, lines, table as? TableUiState.Content, navigator)
                }
            }
        },
        empty = {
            if (host != null && table is TableUiState.Content) {
                val marked = severalMarked(host)
                if (marked != null) SelectionCard(marked, host, table) else MonthSummaryCard(table, host)
            }
        },
    )
}

/** What several marked rows come to, where the card stands beside the table and does not cover it. */
@Composable
private fun severalMarked(host: TableHost): SelectionSummary? {
    val summary by host.model.selection.collectAsState()
    if (LocalWindowLayout.current.size?.cardOverlays != false) return null
    return summary?.takeIf { it.count >= 2 }
}

@Composable
private fun PhoneFeed(
    navigator: Navigator,
    start: FeedStart,
    syncViewModel: SyncButtonViewModel,
    snackbar: SnackbarHostState,
    card: MtCardState<String>,
    /** Opened when the window was wide: kept until its operation is deleted. */
    detail: FeedDetail?,
) {
    val viewModel = koinViewModel<OperationsFeedViewModel>()
    val state by viewModel.state.collectAsState()
    val uncategorized by koinViewModel<UncategorizedViewModel>().state.collectAsState()
    val syncState by syncViewModel.state.collectAsState()
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is FeedEvent.Skipped -> {
                    snackbar.currentSnackbarData?.dismiss()
                    val result = snackbar.showSnackbar("Пропущено", actionLabel = "Вернуть", duration = SnackbarDuration.Short)
                    if (result == SnackbarResult.ActionPerformed) viewModel.unskip(event.key)
                }
                is FeedEvent.Message -> snackbar.showSnackbar(event.text)
            }
        }
    }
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
        onQuery = viewModel::setQuery,
        onResetChips = viewModel::resetChips,
        onResetAll = viewModel::resetAll,
        onLoadMore = viewModel::loadMore,
        onDelete = { id ->
            if (detail != null && detail.afterDelete(id) == null) card.replace(null)
            viewModel.delete(id)
        },
        onRecurringList = { navigator.navigateTo(RecurringRoute) },
        uncategorized = uncategorized,
        onOpenUncategorized = { navigator.navigateTo(UncategorizedRoute) },
        onNew = { navigator.navigateTo(OperationEditorRoute()) },
        onPost = { navigator.navigateTo(postRoute(it, editPlanned = false)) },
        onSkip = viewModel::skip,
        onRule = { navigator.navigateTo(ruleRoute(it)) },
        onEdit = { navigator.navigateTo(postRoute(it, editPlanned = true)) },
    )
}

internal fun postRoute(key: OccurrenceKey, editPlanned: Boolean) = OperationEditorRoute(
    recurringId = key.recurringOperationId.value.toString(),
    occurrenceDate = key.date.toString(),
    editPlanned = editPlanned,
)

internal fun ruleRoute(key: OccurrenceKey) = RecurringFormRoute(recurringId = key.recurringOperationId.value.toString())

@Composable
private fun FeedSnackbarHost(snackbar: SnackbarHostState, modifier: Modifier) {
    SnackbarHost(snackbar, modifier) {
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
    onQuery: (String) -> Unit,
    onResetChips: () -> Unit,
    onResetAll: () -> Unit,
    onLoadMore: () -> Unit,
    onDelete: (OperationId) -> Unit,
    onRecurringList: () -> Unit,
    uncategorized: UncategorizedUiState,
    onOpenUncategorized: () -> Unit,
    onNew: () -> Unit,
    onPost: (OccurrenceKey) -> Unit,
    onSkip: (OccurrenceKey) -> Unit,
    onRule: (OccurrenceKey) -> Unit,
    onEdit: (OccurrenceKey) -> Unit,
) {
    var searching by rememberSaveable { mutableStateOf(start.query != null) }
    var query by rememberSaveable { mutableStateOf(start.query.orEmpty()) }
    // The feed follows the typing after a short pause, not on every key.
    LaunchedEffect(query) {
        delay(SEARCH_DELAY_MILLIS)
        onQuery(query)
    }
    Column(Modifier.fillMaxSize()) {
        if (searching || query.isNotEmpty()) {
            SearchBar(
                text = query,
                onText = { query = it },
                onClose = {
                    searching = false
                    query = ""
                },
            )
        } else {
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
                IconButton(onClick = { searching = true }, modifier = Modifier.semantics { contentDescription = "Поиск операций" }) {
                    MtIcon("search", tint = MonetaTheme.colors.onSurfaceVariant)
                }
                IconButton(onClick = onRecurringList, modifier = Modifier.semantics { contentDescription = SectionName.Recurring.title }) {
                    MtIcon("event_repeat", tint = MonetaTheme.colors.onSurfaceVariant)
                }
                if (sync != null) SyncButton(sync, onSync)
            }
        }
        when (state) {
            FeedUiState.Loading -> MtSkeleton(SkeletonKind.Rows)
            is FeedUiState.Content -> {
                uncategorized.total?.let { total ->
                    BudgetAlertRow(
                        title = uncategorizedTitle(uncategorized.count, total),
                        tone = BudgetAlertTone.Todo,
                        singleLine = true,
                        onClick = onOpenUncategorized,
                        modifier = Modifier.padding(start = Spacing.space4, end = Spacing.space4, bottom = Spacing.space2),
                    )
                }
                FilterChips(state, onMonth, onAccount, onCategory, onTag, onResetChips)
                val found = state.found
                if (found != null && !state.isEmpty) FoundBar(found)
                FeedList(
                    state, start, uncategorized.ids, onOpen, onNew, onLoadMore, onDelete, onPost, onSkip, onRule, onEdit,
                    onResetAll = {
                        searching = false
                        query = ""
                        onResetAll()
                    },
                )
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
    onResetChips: () -> Unit,
) {
    val filter = state.filter
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.space4),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space1),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (filter.hasChips) {
            MtFilterChip(
                label = "Сбросить",
                selected = false,
                onClick = onResetChips,
                modifier = Modifier.minimumInteractiveComponentSize(),
                compact = true,
                leadingIcon = "filter_alt_off",
            )
        }
        FilterChip(state.chips.month, filter.month, state.menus.months, "Месяц", "Всё время", onMonth)
        FilterChip(state.chips.account, filter.accountId, state.menus.accounts, "Счёт", "Все счета", onAccount)
        FilterChip(state.chips.category, filter.categoryId, state.menus.categories, "Категория", "Все категории", onCategory)
        FilterChip(state.chips.tag, filter.tagId, state.menus.tags, "Метка", "Все метки", onTag)
    }
}

/** A chip of the filter row; its choice opens in a sheet, with a search field when the list is long. */
@Composable
private fun <T : Any> FilterChip(
    label: String,
    selected: T?,
    items: List<FilterItem<T>>,
    title: String,
    resetLabel: String,
    onPick: (T?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    MtFilterChip(
        label = label,
        selected = selected != null,
        onClick = { open = true },
        modifier = Modifier.minimumInteractiveComponentSize(),
        dropdown = true,
        compact = true,
    )
    if (open) {
        FilterSheet(
            title = title,
            items = items,
            selected = selected,
            resetLabel = resetLabel,
            onDismiss = { open = false },
            onPick = {
                open = false
                onPick(it)
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T : Any> FilterSheet(
    title: String,
    items: List<FilterItem<T>>,
    selected: T?,
    resetLabel: String,
    onDismiss: () -> Unit,
    onPick: (T?) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    val shown = remember(items, text) { FilterChoices.matching(items, text) }
    MtAdaptiveSheet(onDismissRequest = onDismiss, wideStyle = SheetWideStyle.SidePanel) {
        Text(
            title,
            modifier = Modifier.padding(horizontal = Spacing.space4, vertical = Spacing.space2),
            style = MonetaTheme.roles.nav,
            color = MonetaTheme.colors.onSurface,
        )
        if (items.size > FilterChoices.SEARCH_FROM) {
            SearchField(text, { text = it }, "Найти", Modifier.padding(horizontal = Spacing.space4, vertical = Spacing.space1))
        }
        LazyColumn(Modifier.fillMaxWidth()) {
            if (text.isBlank()) {
                item(key = "reset") { ChoiceRow(resetLabel, indented = false, chosen = selected == null) { onPick(null) } }
            }
            shown.forEachIndexed { index, item ->
                val section = item.section
                if (section != null && section != shown.getOrNull(index - 1)?.section) {
                    item(key = "section-$section") { ListHeader(title = section) }
                }
                item(key = "item-$index-${item.value}") {
                    ChoiceRow(item.label, item.indented, chosen = item.value == selected, item.visual) { onPick(item.value) }
                }
            }
            if (shown.isEmpty()) {
                item(key = "none") {
                    Text(
                        "Ничего не нашлось",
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

@Composable
private fun ChoiceRow(label: String, indented: Boolean, chosen: Boolean, visual: CategoryVisual? = null, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = if (indented) 48.dp else 56.dp)
            .clickable(onClick = onClick)
            .semantics { selected = chosen }
            .padding(start = if (indented) Spacing.space8 else Spacing.space4, end = Spacing.space6, top = Spacing.space2, bottom = Spacing.space2),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (visual != null) CategoryAvatar(visual.icon, visual.color, size = 32.dp, iconSize = 18.dp)
        Text(label, Modifier.weight(1f), style = MonetaTheme.roles.row, color = MonetaTheme.colors.onSurface)
        if (chosen) MtIcon("check", tint = MonetaTheme.colors.primary)
    }
}

/** The header in search mode: back, the field, clear. */
@Composable
private fun SearchBar(text: String, onText: (String) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(
        Modifier.fillMaxWidth().height(64.dp).padding(start = Spacing.space1, end = Spacing.space4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose, modifier = Modifier.semantics { contentDescription = "Закрыть поиск" }) {
            MtIcon("arrow_back", tint = MonetaTheme.colors.onSurfaceVariant)
        }
        SearchField(text, onText, Words.SEARCH_HINT, Modifier.weight(1f).focusRequester(focus))
    }
}

@Composable
internal fun SearchField(text: String, onText: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    val colors = MonetaTheme.colors
    Row(
        modifier.height(48.dp).clip(MtShapes.full).background(colors.surfaceContainerHigh).padding(start = Spacing.space4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon("search", size = 20.dp, tint = colors.onSurfaceVariant)
        Spacer(Modifier.width(Spacing.space2))
        Box(Modifier.weight(1f)) {
            if (text.isEmpty()) {
                Text(placeholder, style = MonetaTheme.typography.bodyLarge, color = colors.onSurfaceVariant, maxLines = 1)
            }
            BasicTextField(
                value = text,
                onValueChange = onText,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                textStyle = MonetaTheme.typography.bodyLarge.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            )
        }
        if (text.isNotEmpty()) {
            IconButton(onClick = { onText("") }, modifier = Modifier.semantics { contentDescription = "Очистить" }) {
                MtIcon("close", tint = colors.onSurfaceVariant)
            }
        } else {
            Spacer(Modifier.width(Spacing.space4))
        }
    }
}

/** «Найдено 4 · −118 600 ֏» under the chips while a filter or the search is on. */
@Composable
private fun FoundBar(found: FoundLine) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.space4, vertical = Spacing.space1)
            .clip(MtShapes.md)
            .background(MonetaTheme.colors.surfaceContainerLow)
            .padding(horizontal = Spacing.space3, vertical = 10.dp),
    ) {
        FoundContent(found.title, found.amounts, stacked = isStacked())
    }
}

/** With a large text a row lays out its parts in one column. */
@Composable
internal fun isStacked(): Boolean = LocalDensity.current.fontScale >= 1.5f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FeedList(
    state: FeedUiState.Content,
    start: FeedStart,
    /** Operations waiting for a category (8.6): their rows carry the «разнести» badge. */
    todo: Set<OperationId>,
    onOpen: (OperationId) -> Unit,
    onNew: () -> Unit,
    onLoadMore: () -> Unit,
    onDelete: (OperationId) -> Unit,
    onPost: (OccurrenceKey) -> Unit,
    onSkip: (OccurrenceKey) -> Unit,
    onRule: (OccurrenceKey) -> Unit,
    onEdit: (OccurrenceKey) -> Unit,
    onResetAll: () -> Unit,
) {
    if (state.isEmpty) {
        EmptyFeed(state.emptyTitle, narrowed = state.filter.isActive, onReset = onResetAll, onNew = onNew)
        return
    }
    val stacked = isStacked()
    var awaitingOpen by rememberSaveable { mutableStateOf(true) }
    val allItems = state.timeline.items
    val items = if (awaitingOpen) allItems else allItems.filterNot { it is FeedItem.Recurring && it.row.actionable }
    // A new filter starts from the anchor, with its own first page.
    val listState = remember(state.filter) { LazyListState(firstVisibleItemIndex = if (start.atTop) 0 else state.timeline.anchorIndex) }
    val hasMore by rememberUpdatedState(state.hasMore)
    val anchorIndex by rememberUpdatedState(state.timeline.anchorIndex)
    FollowAnchor(listState, anchorIndex, items.getOrNull(anchorIndex)?.key)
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
    // A short feed ends before the anchor can reach the top: the list stops at its end with the planned rows above the
    // anchor, the lowest one cut in half. The space under the last item is sized so that the anchor can stand first, and a
    // list that was stopped at its end goes back to the anchor once the space has grown. Nothing else moves the list.
    val density = LocalDensity.current
    var tail by remember(state.filter) { mutableStateOf(FAB_SPACE) }
    LaunchedEffect(listState, anchorIndex) {
        if (anchorIndex <= 0) return@LaunchedEffect
        var backToAnchor = false
        snapshotFlow { listState.layoutInfo }.collect { info ->
            if (backToAnchor) {
                backToAnchor = false
                listState.scrollToItem(anchorIndex)
                return@collect
            }
            val anchor = info.visibleItemsInfo.firstOrNull { it.index == anchorIndex } ?: return@collect
            val end = info.visibleItemsInfo.lastOrNull()?.takeIf { it.key == FAB_SPACE_KEY } ?: return@collect
            val missing = info.viewportEndOffset - info.viewportStartOffset - (end.offset - anchor.offset)
            val needed = maxOf(FAB_SPACE, with(density) { missing.toDp() })
            if (abs((needed - tail).value) < 1f) return@collect
            backToAnchor = needed > tail && !listState.canScrollForward && listState.firstVisibleItemIndex < anchorIndex
            tail = needed
        }
    }

    // Shown only while the anchor itself is out of sight above: scrolled up into the planned days.
    val showToday by remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: return@derivedStateOf false
            anchorIndex > 0 && last < anchorIndex
        }
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            items(items, key = { it.key }) { item ->
                when (item) {
                    is FeedItem.Header -> ListHeader(title = item.title, trailing = item.total, stacked = stacked)
                    is FeedItem.Awaiting -> ListHeader(
                        title = item.title,
                        modifier = Modifier
                            .clickable(onClickLabel = if (awaitingOpen) "Свернуть" else "Развернуть") { awaitingOpen = !awaitingOpen },
                        icon = if (awaitingOpen) "expand_less" else "expand_more",
                        trailing = item.total,
                        planned = true,
                        stacked = stacked,
                    )
                    is FeedItem.Anchor -> AnchorButton(item.title) { scope.launch { listState.animateScrollToItem(0) } }
                    is FeedItem.Recurring -> {
                        // «Провести» and «Пропустить» are in the sheet: the awaited rows are compact, as are the planned ones.
                        PlannedFeedRow(item.row.content(), stacked) { openedKey = item.key }
                    }
                    is FeedItem.Future -> {
                        val row = item.row
                        SwipeToDelete(enabled = true, onDelete = { onDelete(row.operationId) }) {
                            PlannedFeedRow(row.content(), stacked) { onOpen(row.operationId) }
                        }
                    }
                    is FeedItem.Operation -> {
                        val row = item.row
                        SwipeToDelete(enabled = true, onDelete = { onDelete(row.operationId) }) {
                            FeedOperationRow(row.content(TODO_BADGE.takeIf { row.operationId in todo }), stacked) { onOpen(row.operationId) }
                        }
                    }
                }
            }
            item(key = FAB_SPACE_KEY) { Spacer(Modifier.height(tail)) }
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
        MtAdaptiveSheet(onDismissRequest = { openedKey = null }, showDragHandle = false) {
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

/** A lazy list keeps the item it stood at: a new day above it would stay out of sight. A feed scrolled away is left alone. */
@Composable
private fun FollowAnchor(listState: LazyListState, index: Int, key: String?) {
    var followed by remember(listState) { mutableStateOf(index to key) }
    // Before the new items are laid out.
    SideEffect {
        val (oldIndex, oldKey) = followed
        if (key != oldKey && listState.firstVisibleItemIndex == oldIndex && listState.firstVisibleItemScrollOffset == 0) {
            listState.requestScrollToItem(index)
        }
        if (followed != index to key) followed = index to key
    }
}

/** «Выше — запланированное до 31 декабря · 9»: scrolls to the top of the planned days. */
@Composable
private fun AnchorButton(title: String, onClick: () -> Unit) {
    val planned = MonetaTheme.extendedColors.planned
    Row(
        Modifier.fillMaxWidth().heightIn(min = 32.dp).clickable(onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space1, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon("expand_less", size = 18.dp, tint = planned)
        Text(title, style = MonetaTheme.roles.small.copy(fontWeight = FontWeight.Medium), color = planned)
    }
}

/** The floating chip «К сегодня» while the list is scrolled into the planned days. */
@Composable
private fun TodayChip(modifier: Modifier, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    Surface(
        onClick = onClick,
        modifier = modifier.height(40.dp),
        shape = MtShapes.md,
        color = colors.secondaryContainer,
        contentColor = colors.onSecondaryContainer,
        shadowElevation = 6.dp,
    ) {
        Row(
            Modifier.padding(horizontal = Spacing.space4),
            horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MtIcon("arrow_downward", size = 20.dp, tint = colors.onSecondaryContainer)
            Text("К сегодня", style = MonetaTheme.roles.label, color = colors.onSecondaryContainer)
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
private fun EmptyFeed(title: String, narrowed: Boolean, onReset: () -> Unit, onNew: () -> Unit) {
    MtEmpty(if (narrowed) "search_off" else "receipt_long", title, Modifier.fillMaxSize()) {
        if (narrowed) {
            MtButton("Сбросить фильтры", onReset, variant = ButtonVariant.Tonal)
        } else {
            MtButton("Новая операция", onNew)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FeedOperationRow(row: OperationRowUi, stacked: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .combinedClickable(onClick = onClick)
            .padding(horizontal = Spacing.space4, vertical = Spacing.space2),
        contentAlignment = Alignment.CenterStart,
    ) {
        OperationRowContent(row, stacked)
    }
}

/** The dashed frame of what is not posted yet. */
@Composable
private fun PlannedFeedRow(row: PlannedRowUiContent, stacked: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.space2, vertical = Spacing.space1)
            .clip(MtShapes.md)
            .dashedBorder(1.5.dp, MonetaTheme.extendedColors.planned, MtShapes.md)
            .clickable(onClick = onClick)
            .padding(Spacing.space2),
    ) {
        PlannedRowContent(row, stacked)
    }
}
