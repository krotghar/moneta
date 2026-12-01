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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.moneytracker.core.designsystem.component.Amount
import app.moneytracker.core.designsystem.component.AmountKind
import app.moneytracker.core.designsystem.component.ListHeader
import app.moneytracker.core.designsystem.component.MtFilterChip
import app.moneytracker.core.designsystem.component.OperationRow
import app.moneytracker.core.designsystem.component.PlannedBadge
import app.moneytracker.core.designsystem.component.dashedBorder
import app.moneytracker.core.designsystem.theme.withCurrencyGlyphs
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.MtShapes
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.category.CategoryId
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
        onOpen = { navigator.navigateTo(OperationEditorRoute(it.operationId.value.toString())) },
        onMonth = viewModel::setMonth,
        onAccount = viewModel::setAccount,
        onCategory = viewModel::setCategory,
        onTag = viewModel::setTag,
        onLoadMore = viewModel::loadMore,
    )
}

@Composable
private fun FeedScreen(
    state: FeedUiState,
    onOpen: (FeedRow) -> Unit,
    onMonth: (YearMonth?) -> Unit,
    onAccount: (AccountId?) -> Unit,
    onCategory: (CategoryId?) -> Unit,
    onTag: (TagId?) -> Unit,
    onLoadMore: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = Spacing.space4), contentAlignment = Alignment.CenterStart) {
            Text("Операции", style = MoneyTrackerTheme.typography.headlineSmall, color = MoneyTrackerTheme.colors.onSurface)
        }
        when (state) {
            FeedUiState.Loading -> Unit
            is FeedUiState.Content -> {
                FilterChips(state, onMonth, onAccount, onCategory, onTag)
                FeedList(state, onOpen, onLoadMore)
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
private fun FeedList(state: FeedUiState.Content, onOpen: (FeedRow) -> Unit, onLoadMore: () -> Unit) {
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
            items(planned.rows, key = { "planned-${it.id}" }) { PlannedRow(it) }
        }
        state.days.forEach { day ->
            item(key = "day-${day.header}") { ListHeader(title = day.header) }
            items(day.rows, key = { it.operationId.value.toString() }) { row ->
                OperationRow(
                    title = row.title,
                    subtitle = row.subtitle,
                    avatar = row.avatar,
                    amount = row.amount,
                    amountKind = row.amountKind,
                    onClick = { onOpen(row) },
                    secondaryAmount = row.secondary,
                    secondaryPrefix = row.secondaryPrefix,
                    subtitleIcon = row.subtitleIcon,
                    tags = row.tags,
                )
            }
        }
        item(key = "fab-space") { Spacer(Modifier.height(88.dp)) }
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

/** Planned operation for reference: the posting actions come with recurring operations (3.1). */
@Composable
private fun PlannedRow(item: PlannedOperation) {
    val planned = MoneyTrackerTheme.extendedColors.planned
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.space3, vertical = Spacing.space1)
            .clip(MtShapes.md)
            .dashedBorder(1.5.dp, planned, MtShapes.md)
            .padding(horizontal = Spacing.space1, vertical = Spacing.space2),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).dashedBorder(1.5.dp, planned, MtShapes.full), contentAlignment = Alignment.Center) {
            MtIcon(item.icon, tint = planned)
        }
        Column(Modifier.weight(1f)) {
            Text(
                item.title,
                style = MoneyTrackerTheme.typography.bodyLarge,
                color = MoneyTrackerTheme.colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                PlannedBadge(item.badge)
                Text(
                    withCurrencyGlyphs(item.subtitle),
                    style = MoneyTrackerTheme.typography.bodySmall,
                    color = MoneyTrackerTheme.colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Amount(item.amount, if (item.income) AmountKind.Income else AmountKind.Expense, color = planned)
    }
}
