package app.moneta.feature.operations.ios

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.content.AlertContent
import app.moneta.core.designsystem.content.FoundContent
import app.moneta.core.designsystem.content.MtEmpty
import app.moneta.core.designsystem.content.OperationMark
import app.moneta.core.designsystem.content.OperationRowContent
import app.moneta.core.designsystem.content.OperationRowUi
import app.moneta.core.designsystem.content.PlannedRowContent
import app.moneta.core.designsystem.content.PlannedRowUiContent
import app.moneta.core.designsystem.content.content
import app.moneta.core.designsystem.ios.CapsuleButton
import app.moneta.core.designsystem.text.uncategorizedTitle
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.ios.GroupCell
import app.moneta.core.designsystem.ios.GroupHeader
import app.moneta.core.designsystem.ios.IosMetrics
import app.moneta.core.designsystem.ios.IosText
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.LinkedList
import app.moneta.core.designsystem.ios.PressableRow
import app.moneta.core.designsystem.ios.RowAction
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.ScrollLink
import app.moneta.core.designsystem.ios.SearchField
import app.moneta.core.designsystem.ios.SwipeRow
import app.moneta.core.designsystem.ios.SwipeState
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.designsystem.ios.spokenRow
import app.moneta.core.designsystem.mapping.PlannedRowUi
import app.moneta.core.designsystem.text.Words
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.feature.operations.uncategorized.TODO_BADGE
import kotlinx.coroutines.flow.first

/** What the rows of the feed do; the sheets and the screens they open are native. */
internal class FeedActions(
    val open: (OperationId) -> Unit,
    val repeat: (OperationId) -> Unit,
    val delete: (OperationId) -> Unit,
    val openPlanned: (OccurrenceKey) -> Unit,
    val post: (OccurrenceKey) -> Unit,
    val skip: (OccurrenceKey) -> Unit,
    val uncategorized: () -> Unit,
    val toPlanned: () -> Unit,
    val more: () -> Unit,
    val search: (String) -> Unit,
    val toggleAwaiting: () -> Unit,
    val newOperation: () -> Unit,
    val closeSearch: () -> Unit,
    val searchTakesFocus: () -> Boolean,
    val filters: FilterActions,
)

/** How many rows before the end the next page of days is asked for: a fast fling must not run into the end. */
private const val PREFETCH = 60

@Composable
internal fun FeedList(link: ScrollLink, items: List<IosFeedItem>, hasMore: Boolean, actions: FeedActions) {
    val swipes = remember { SwipeState() }
    // A list that moves closes the open row, as the system one does.
    LaunchedEffect(link) { link.onDragStart = swipes::close }
    val state = rememberLazyListState()
    if (hasMore) {
        LaunchedEffect(state, items.size) {
            snapshotFlow { state.firstVisibleItemIndex }.first { it > items.size - PREFETCH }
            actions.more()
        }
    }
    LinkedList(link, items, state = state, menu = { it.menu(actions) }, anchor = remember(items) { feedAnchor(items) }) {
        items(items, key = { it.key }, contentType = { it::class }) { item ->
            FeedItemView(item, link, swipes, actions)
        }
    }
}

private fun IosFeedItem.menu(actions: FeedActions): List<RowAction> = when (this) {
    is IosFeedItem.Operation -> {
        val id = row.operationId
        listOfNotNull(
            RowAction("Изменить", "edit") { actions.open(id) },
            if (row.isDebt) null else RowAction("Повторить", "repeat") { actions.repeat(id) },
            RowAction("Удалить", "delete", destructive = true) { actions.delete(id) },
        )
    }
    is IosFeedItem.Occurrence -> if (due) {
        dueActions(row, actions)
    } else {
        emptyList()
    }
    else -> emptyList()
}

@Composable
private fun FeedItemView(item: IosFeedItem, link: ScrollLink, swipes: SwipeState, actions: FeedActions) {
    when (item) {
        is IosFeedItem.Search -> SearchField(
            item.text,
            actions.search,
            Words.SEARCH_HINT,
            actions.closeSearch,
            Modifier.padding(horizontal = IosMetrics.Margin).padding(bottom = 7.dp),
            takesFocus = actions.searchTakesFocus,
        )
        is IosFeedItem.Uncategorized -> UncategorizedPlate(item, actions.uncategorized)
        is IosFeedItem.Filters -> FilterRow(item, actions.filters)
        is IosFeedItem.Found -> FoundCard(item)
        is IosFeedItem.Above -> AboveLine(item.title, actions.toPlanned)
        is IosFeedItem.Header -> GroupHeader(
            item.title,
            item.total,
            item.total?.let(::spokenAmount),
            color = if (item.expanded == null) Color.Unspecified else IosTheme.colors.planned,
            expanded = item.expanded,
            onClick = actions.toggleAwaiting.takeIf { item.expanded != null },
        )
        is IosFeedItem.Occurrence -> PlannedRow(
            item.row.content(),
            item.place,
            { actions.openPlanned(item.row.key) },
            actions = if (item.due) dueActions(item.row, actions) else emptyList(),
        )
        is IosFeedItem.Future -> PlannedRow(item.row.content(), item.place, { actions.open(item.row.operationId) })
        is IosFeedItem.Operation -> SwipedOperation(item, link, swipes, actions)
        is IosFeedItem.Empty -> MtEmpty(if (item.narrowed) "search_off" else "receipt_long", item.title) {
            if (!item.narrowed) CapsuleButton("Новая операция", actions.newOperation)
        }
    }
}

@Composable
private fun UncategorizedPlate(item: IosFeedItem.Uncategorized, onClick: () -> Unit) {
    val title = uncategorizedTitle(item.count, item.total)
    GroupCell(RowPlace.Single, Modifier.padding(bottom = 7.dp)) {
        PressableRow(onClick, Modifier.spokenRow(spokenAmount(title), onClick = onClick)) {
            AlertContent(title, MtIcons.UNCATEGORIZED, IosTheme.colors.orange, stacked = IosTheme.type.large, singleLine = true)
        }
    }
}

@Composable
private fun FoundCard(item: IosFeedItem.Found) {
    val spoken = spokenAmount(listOfNotNull(item.title, item.amounts).joinToString(", "))
    GroupCell(RowPlace.Single, Modifier.padding(bottom = 7.dp).clearAndSetSemantics { contentDescription = spoken }) {
        FoundContent(item.title, item.amounts, IosTheme.type.large, Modifier.padding(horizontal = IosMetrics.Margin, vertical = 10.dp))
    }
}

@Composable
private fun AboveLine(title: String, onClick: () -> Unit) {
    val planned = IosTheme.colors.planned
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .heightIn(min = 44.dp)
            .clickable(interactionSource = null, indication = null, onClick = onClick)
            .clearAndSetSemantics {
                role = Role.Button
                contentDescription = title
                onClick { onClick(); true }
            },
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon("expand_less", size = 18.dp, tint = planned)
        IosText(title, MonetaTheme.roles.small.copy(fontWeight = FontWeight.Medium), planned)
    }
}

@Composable
private fun SwipedOperation(item: IosFeedItem.Operation, link: ScrollLink, swipes: SwipeState, actions: FeedActions) {
    val row = item.row
    val id = row.operationId
    val repeat = if (row.isDebt) null else remember(id, actions) { RowAction("Повторить", "repeat") { actions.repeat(id) } }
    val delete = remember(id, actions) { RowAction("Удалить", "delete", destructive = true) { actions.delete(id) } }
    val content = row.content(TODO_BADGE.takeIf { item.todo })
    GroupCell(item.place, separatorInset = IosMetrics.TextInset) {
        SwipeRow(item.key, link, swipes, leading = repeat, trailing = delete) { onTap ->
            val open = onTap { actions.open(id) }
            PressableRow(open, Modifier.spokenRow(content.spoken(), listOfNotNull(repeat, delete), open)) {
                OperationRowContent(content, IosTheme.type.large, Modifier.weight(1f), showAvatar = !IosTheme.type.huge)
            }
        }
    }
}

private fun OperationRowUi.spoken(): String = listOfNotNull(
    title,
    spokenAmount(amountText(amount, amountKind)),
    todo,
    when (mark) {
        OperationMark.Refund -> "Возврат"
        OperationMark.Recurring -> "Регулярная"
        null -> null
    },
    subtitle.takeIf { it.isNotEmpty() },
    tags.takeIf { it.isNotEmpty() }?.joinToString(" · ") { "#${it.name}" },
    alert?.let(::spokenAmount),
).joinToString(", ")

/** The gap of «27 дек»: the two stay in one line. */
internal val dayAndMonth = Regex("(?<=\\d) ")

private fun dueActions(row: PlannedRowUi, actions: FeedActions): List<RowAction> = listOf(
    RowAction("Провести", "check") { actions.post(row.key) },
    RowAction("Пропустить", "event_busy") { actions.skip(row.key) },
)

/** «Провести» and «Пропустить» are in the sheet it opens, in the menu of the held row and in the actions of VoiceOver. */
@Composable
private fun PlannedRow(row: PlannedRowUiContent, place: RowPlace, onClick: () -> Unit, actions: List<RowAction> = emptyList()) {
    val spoken = listOf(row.title, spokenAmount(amountText(row.amount, row.amountKind)), row.badge, row.subtitle).filter { it.isNotEmpty() }.joinToString(", ")
    GroupCell(place, separatorInset = IosMetrics.TextInset) {
        PressableRow(onClick, Modifier.spokenRow(spoken, actions, onClick)) {
            PlannedRowContent(row, IosTheme.type.large, Modifier.weight(1f), showAvatar = !IosTheme.type.huge)
        }
    }
}
