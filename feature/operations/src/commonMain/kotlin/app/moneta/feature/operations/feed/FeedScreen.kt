package app.moneta.feature.operations.feed

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.focusable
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
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import app.moneta.core.designsystem.component.MtAdaptiveSheet
import app.moneta.core.designsystem.component.MtCardCloseButton
import app.moneta.core.designsystem.component.MtCardLayout
import app.moneta.core.designsystem.component.rememberMtCardState
import app.moneta.core.designsystem.component.SheetWideStyle
import app.moneta.core.designsystem.component.isWideLayout
import app.moneta.feature.operations.entry.DETAIL_MAX_WIDTH
import app.moneta.feature.operations.entry.EntryScreen
import app.moneta.feature.operations.entry.EntryTarget
import kotlinx.datetime.YearMonth
import org.koin.compose.viewmodel.koinViewModel

private const val LOAD_AHEAD_ITEMS = 20
private const val SEARCH_DELAY_MILLIS = 250L
private const val FAB_SPACE_KEY = "fab-space"
private val FAB_SPACE = 88.dp

/** The end of the list on a wide window, which has no «+» over the feed: room for the chip «К сегодня» only. */
private val WIDE_TAIL = 56.dp

/** Above the «+» of the shell; the snackbar of a deleted operation lies under it. */
private val SNACKBAR_BOTTOM = 88.dp

/** The entry content and its keypad are made for 360; the wave that redoes the section drops it. */
private val MIN_CARD_WIDTH = 360.dp

/**
 * How the desktop preview opens the feed: scrolled to the very top, with the sheet of a rule open, searching [query], or
 * with [detail] in the right column of a wide window.
 */
internal data class FeedStart(
    val atTop: Boolean = false,
    val sheetOfRule: RecurringOperationId? = null,
    val query: String? = null,
    val detail: FeedDetail? = null,
)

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
    val wide = isWideLayout()
    // The card of a wide window; on a narrow one its item is kept but not shown, and rows open by navigation.
    val detailText = rememberSaveable { mutableStateOf(start.detail?.encode()) }
    val card = rememberMtCardState(detailText)
    val detail = FeedDetail.decode(detailText.value)
    val show = { next: FeedDetail -> card.show(next.encode()) }
    val newPending by viewModel.requests.newOperationPending.collectAsState()
    LaunchedEffect(newPending, wide) {
        if (!newPending || !viewModel.requests.takeNewOperation()) return@LaunchedEffect
        // The shell has already asked about unsaved text.
        if (wide) card.replace(FeedDetail.New.encode()) else navigator.navigateTo(OperationEditorRoute())
    }
    MtCardLayout(
        state = card,
        minCardWidth = MIN_CARD_WIDTH,
        modifier = Modifier.background(MonetaTheme.colors.surface),
        main = {
            // Focusable on a wide window: the focus coming back from the card must not fall into the search field,
            // where the shortcuts of the shell are silent.
            Box(Modifier.fillMaxSize().then(if (wide) Modifier.focusable() else Modifier)) {
                FeedScreen(
                    state = state,
                    start = start,
                    wide = wide,
                    selected = detail.takeIf { wide },
                    sync = syncState,
                    onSync = syncViewModel::onTap,
                    onOpen = { if (wide) show(FeedDetail.Operation(it)) else navigator.navigateTo(OperationEditorRoute(it.value.toString())) },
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
                    onOpenPlanned = if (wide) ({ show(FeedDetail.Planned(it)) }) else null,
                    onPost = { navigator.navigateTo(postRoute(it, editPlanned = false)) },
                    onSkip = viewModel::skip,
                    onRule = { navigator.navigateTo(ruleRoute(it)) },
                    onEdit = { navigator.navigateTo(postRoute(it, editPlanned = true)) },
                )
                // Above the chip «К сегодня» on either width (on a narrow one also above the «+» of the shell).
                FeedSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = SNACKBAR_BOTTOM))
            }
        },
        card = { text ->
            FeedDetailPane(
                detail = FeedDetail.decode(text),
                state = state,
                navigator = navigator,
                onShow = show,
                onClose = card::close,
                onGone = { card.replace(null) },
                onSkip = viewModel::skip,
            )
        },
        empty = { FeedPlaceholder(onNew = { show(FeedDetail.New) }) },
    )
}

private fun postRoute(key: OccurrenceKey, editPlanned: Boolean) = OperationEditorRoute(
    recurringId = key.recurringOperationId.value.toString(),
    occurrenceDate = key.date.toString(),
    editPlanned = editPlanned,
)

private fun ruleRoute(key: OccurrenceKey) = RecurringFormRoute(recurringId = key.recurringOperationId.value.toString())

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

/** The right column of a wide window: the entry screen of [detail] or the card of an occurrence, without navigation. */
@Composable
private fun FeedDetailPane(
    detail: FeedDetail?,
    state: FeedUiState,
    navigator: Navigator,
    onShow: (FeedDetail) -> Unit,
    onClose: () -> Unit,
    /** Closes without asking: the shown occurrence is skipped or gone. */
    onGone: () -> Unit,
    onSkip: (OccurrenceKey) -> Unit,
) {
    val close = onClose
    when (detail) {
        null -> Unit
        is FeedDetail.Operation -> EntryScreen(navigator, EntryTarget.Edit(detail.id), onClose = close)
        FeedDetail.New -> EntryScreen(navigator, EntryTarget.New, onClose = close)
        is FeedDetail.Post -> EntryScreen(
            navigator,
            EntryTarget.Post(detail.key.recurringOperationId, detail.key.date, detail.editPlanned),
            onClose = close,
        )
        is FeedDetail.Planned -> {
            val content = state as? FeedUiState.Content ?: return
            val sheet = content.occurrences[detail.key]
            // Posted or skipped elsewhere: the card goes, as the sheet does on a phone. A filter does not hide it.
            if (sheet == null) {
                LaunchedEffect(detail) { onGone() }
                return
            }
            // The card of the sheet in the middle of the column, its corners all rounded: it stands apart, not at an edge.
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                MtCardCloseButton(Modifier.align(Alignment.End).padding(top = Spacing.space2, end = Spacing.space2))
                PlannedSheetContent(
                    ui = sheet,
                    onPost = { onShow(FeedDetail.Post(detail.key, editPlanned = false)) },
                    onSkip = {
                        onGone()
                        onSkip(detail.key)
                    },
                    onRule = { navigator.navigateTo(ruleRoute(detail.key)) },
                    onEdit = { onShow(FeedDetail.Post(detail.key, editPlanned = true)) },
                    modifier = Modifier.padding(Spacing.space6).widthIn(max = DETAIL_MAX_WIDTH).clip(MtShapes.xl),
                )
            }
        }
    }
}

/** The right column with nothing open (decision 1a of W3.1): a hint and «Новая операция». */
@Composable
private fun FeedPlaceholder(onNew: () -> Unit) {
    val colors = MonetaTheme.colors
    Column(
        Modifier.fillMaxSize().padding(Spacing.space8),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.space3, Alignment.CenterVertically),
    ) {
        MtIcon("arrow_back", size = 48.dp, tint = colors.onSurfaceVariant)
        Text(
            "Выберите операцию в списке",
            style = MonetaTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        MtButton("Новая операция", onNew, variant = ButtonVariant.Tonal, icon = "add")
    }
}

@Composable
private fun FeedScreen(
    state: FeedUiState,
    start: FeedStart,
    wide: Boolean,
    /** What the right column shows (wide only): its row is marked. */
    selected: FeedDetail?,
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
    /** Opens an occurrence in the right column; `null` — in a sheet (narrow). */
    onOpenPlanned: ((OccurrenceKey) -> Unit)?,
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
        // A wide window has room for the field under the title (decision 3a of W3.1); a query typed there stays shown
        // in the search bar when the window narrows.
        if (!wide && (searching || query.isNotEmpty())) {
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
                if (!wide) {
                    IconButton(onClick = { searching = true }, modifier = Modifier.semantics { contentDescription = "Поиск операций" }) {
                        MtIcon("search", tint = MonetaTheme.colors.onSurfaceVariant)
                    }
                }
                IconButton(onClick = onRecurringList, modifier = Modifier.semantics { contentDescription = "Регулярные операции" }) {
                    MtIcon("event_repeat", tint = MonetaTheme.colors.onSurfaceVariant)
                }
                // A wide window shows the sync state in the side panel.
                if (sync != null && !wide) SyncButton(sync, onSync)
            }
            if (wide) {
                SearchField(
                    query,
                    { query = it },
                    "Получатель, комментарий, сумма",
                    Modifier.fillMaxWidth().padding(start = Spacing.space4, end = Spacing.space4, bottom = Spacing.space2),
                )
            }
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
                FilterChips(state, onMonth, onAccount, onCategory, onTag, onResetChips)
                val found = state.found
                if (found != null && !state.isEmpty) FoundBar(found)
                FeedList(
                    state, start, wide, selected, uncategorized.ids, onOpen, onLoadMore, onDelete, onOpenPlanned, onPost, onSkip, onRule, onEdit,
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
            MtButton("Сбросить", onResetChips, variant = ButtonVariant.Text)
        }
        FilterChip(state.chips.month, filter.month != null, state.menus.months, "Месяц", "Всё время", onMonth)
        FilterChip(state.chips.account, filter.accountId != null, state.menus.accounts, "Счёт", "Все счета", onAccount)
        FilterChip(state.chips.category, filter.categoryId != null, state.menus.categories, "Категория", "Все категории", onCategory)
        FilterChip(state.chips.tag, filter.tagId != null, state.menus.tags, "Метка", "Все метки", onTag)
    }
}

/** A chip of the filter row; its choice opens in a sheet, with a search field when the list is long. */
@Composable
private fun <T : Any> FilterChip(
    label: String,
    selected: Boolean,
    items: List<FilterItem<T>>,
    title: String,
    resetLabel: String,
    onPick: (T?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    MtFilterChip(
        label = label,
        selected = selected,
        onClick = { open = true },
        modifier = Modifier.minimumInteractiveComponentSize(),
        dropdown = true,
        compact = true,
    )
    if (open) {
        FilterSheet(
            title = title,
            items = items,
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
            style = MonetaTheme.typography.titleLarge,
            color = MonetaTheme.colors.onSurface,
        )
        if (items.size > FilterChoices.SEARCH_FROM) {
            SearchField(text, { text = it }, "Найти", Modifier.padding(horizontal = Spacing.space4, vertical = Spacing.space1))
        }
        LazyColumn(Modifier.fillMaxWidth()) {
            if (text.isBlank()) {
                item(key = "reset") { ChoiceRow(resetLabel, indented = false) { onPick(null) } }
            }
            shown.forEachIndexed { index, item ->
                val section = item.section
                if (section != null && section != shown.getOrNull(index - 1)?.section) {
                    item(key = "section-$section") { ListHeader(title = section) }
                }
                item(key = "item-$index-${item.value}") { ChoiceRow(item.label, item.indented) { onPick(item.value) } }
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
private fun ChoiceRow(label: String, indented: Boolean, onClick: () -> Unit) {
    Text(
        label,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(start = if (indented) Spacing.space8 else Spacing.space4, end = Spacing.space4, top = 14.dp, bottom = 14.dp),
        style = MonetaTheme.typography.bodyLarge,
        color = MonetaTheme.colors.onSurface,
    )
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
        SearchField(text, onText, "Получатель, комментарий, сумма", Modifier.weight(1f).focusRequester(focus))
    }
}

@Composable
private fun SearchField(text: String, onText: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    val colors = MonetaTheme.colors
    Row(
        modifier.height(48.dp).clip(MtShapes.full).background(colors.surfaceContainerHigh).padding(start = Spacing.space4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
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
    val colors = MonetaTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.space4, vertical = Spacing.space1)
            .clip(MtShapes.sm)
            .background(colors.surfaceContainer)
            .padding(horizontal = Spacing.space3, vertical = Spacing.space2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(found.title, style = MonetaTheme.typography.bodyMedium, color = colors.onSurface, modifier = Modifier.weight(1f))
        if (found.amounts != null) {
            Text(
                withCurrencyGlyphs(found.amounts),
                style = MonetaTheme.amountTypography.small,
                color = colors.onSurface,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FeedList(
    state: FeedUiState.Content,
    start: FeedStart,
    wide: Boolean,
    selected: FeedDetail?,
    /** Operations waiting for a category (8.6): their rows carry the «разнести» badge. */
    todo: Set<OperationId>,
    onOpen: (OperationId) -> Unit,
    onLoadMore: () -> Unit,
    onDelete: (OperationId) -> Unit,
    onOpenPlanned: ((OccurrenceKey) -> Unit)?,
    onPost: (OccurrenceKey) -> Unit,
    onSkip: (OccurrenceKey) -> Unit,
    onRule: (OccurrenceKey) -> Unit,
    onEdit: (OccurrenceKey) -> Unit,
    onResetAll: () -> Unit,
) {
    if (state.isEmpty) {
        EmptyFeed(state.emptyTitle, wide, onReset = if (state.filter.isActive) onResetAll else null)
        return
    }
    var awaitingOpen by rememberSaveable { mutableStateOf(true) }
    val allItems = state.timeline.items
    val items = if (awaitingOpen) allItems else allItems.filterNot { it is FeedItem.Recurring && it.row.actionable }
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
    // A short feed ends before the anchor can reach the top: the list stops at its end with the planned rows above the
    // anchor, the lowest one cut in half. The space under the last item is sized so that the anchor can stand first, and a
    // list that was stopped at its end goes back to the anchor once the space has grown. Nothing else moves the list.
    val density = LocalDensity.current
    val minTail = if (wide) WIDE_TAIL else FAB_SPACE
    var tail by remember(state.filter, minTail) { mutableStateOf(minTail) }
    LaunchedEffect(listState, anchorIndex, minTail) {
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
            val needed = maxOf(minTail, with(density) { missing.toDp() })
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
                    is FeedItem.Header -> ListHeader(title = item.title, trailing = item.total)
                    is FeedItem.Awaiting -> ListHeader(
                        title = item.title,
                        modifier = Modifier
                            .clickable(onClickLabel = if (awaitingOpen) "Свернуть" else "Развернуть") { awaitingOpen = !awaitingOpen },
                        icon = if (awaitingOpen) "expand_less" else "expand_more",
                        trailing = item.total,
                        planned = true,
                    )
                    is FeedItem.Anchor -> AnchorButton(item.title) { scope.launch { listState.animateScrollToItem(0) } }
                    is FeedItem.Recurring -> {
                        val row = item.row
                        // «Провести» and «Пропустить» are in the sheet: the awaited rows are compact, as are the planned ones.
                        PlannedOperationRow(
                            title = row.title,
                            subtitle = row.subtitle,
                            icon = row.icon,
                            badge = row.badge,
                            amount = row.amount,
                            onClick = { if (onOpenPlanned != null) onOpenPlanned(row.key) else openedKey = item.key },
                            onSkip = null,
                            onPost = null,
                            modifier = Modifier.selectedRow(wide, selected.isOf(row.key)),
                            amountKind = row.amountKind,
                            badgeLate = row.overdue,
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
                                modifier = Modifier.selectedRow(wide, selected.isOf(row.operationId)),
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
                                modifier = Modifier.selectedRow(wide, selected.isOf(row.operationId)),
                                secondaryAmount = row.secondary,
                                secondaryPrefix = row.secondaryPrefix,
                                subtitleIcon = row.subtitleIcon,
                                tags = row.tags,
                                reconciled = row.reconciled,
                                alert = row.alert,
                                todo = TODO_BADGE.takeIf { row.operationId in todo },
                            )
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
private fun EmptyFeed(title: String, wide: Boolean, onReset: (() -> Unit)?) {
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
        if (onReset != null) {
            MtButton("Сбросить фильтры", onReset, modifier = Modifier.padding(top = Spacing.space3), variant = ButtonVariant.Tonal)
        } else {
            Text(
                if (wide) "Нажмите «Новая операция», чтобы добавить" else "Нажмите +, чтобы добавить",
                modifier = Modifier.padding(top = Spacing.space1),
                style = MonetaTheme.typography.bodyMedium,
                color = MonetaTheme.colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private fun FeedDetail?.isOf(id: OperationId): Boolean = (this as? FeedDetail.Operation)?.id == id

private fun FeedDetail?.isOf(key: OccurrenceKey): Boolean = when (this) {
    is FeedDetail.Planned -> this.key == key
    is FeedDetail.Post -> this.key == key
    else -> false
}

/**
 * The row open in the right column of a wide window: marked by the background and named selected to a screen reader.
 * Narrow — nothing: the row is a link there, as before.
 */
private fun Modifier.selectedRow(wide: Boolean, selected: Boolean): Modifier = if (!wide) {
    this
} else {
    composed {
        val background = if (selected) MonetaTheme.colors.secondaryContainer else Color.Transparent
        background(background).semantics { this.selected = selected }
    }
}
