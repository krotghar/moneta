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
import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.OperationAvatar
import app.moneta.core.designsystem.component.iconName
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.ios.EmptyNote
import app.moneta.core.designsystem.ios.FittedText
import app.moneta.core.designsystem.ios.GroupCell
import app.moneta.core.designsystem.ios.GroupHeader
import app.moneta.core.designsystem.ios.IosMetrics
import app.moneta.core.designsystem.ios.IosText
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.LinkedList
import app.moneta.core.designsystem.ios.PressableRow
import app.moneta.core.designsystem.ios.RowAction
import app.moneta.core.designsystem.ios.RowAvatar
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.ScrollLink
import app.moneta.core.designsystem.ios.SearchField
import app.moneta.core.designsystem.ios.SwipeRow
import app.moneta.core.designsystem.ios.SwipeState
import app.moneta.core.designsystem.ios.WordsText
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.designsystem.ios.spokenRow
import app.moneta.core.designsystem.ios.tabular
import app.moneta.core.designsystem.mapping.PlannedRowUi
import app.moneta.core.designsystem.text.Words
import app.moneta.core.designsystem.text.uncategorizedCount
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.feature.operations.feed.FeedRow
import app.moneta.feature.operations.feed.PlannedOperation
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
        is IosFeedItem.Uncategorized -> UncategorizedRow(item, actions.uncategorized)
        is IosFeedItem.Filters -> FilterRow(item, actions.filters)
        is IosFeedItem.Found -> IosText(
            item.text,
            IosTheme.type.subheadline.tabular(),
            IosTheme.colors.secondary,
            Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 4.dp).clearAndSetSemantics { contentDescription = spokenAmount(item.text) },
        )
        is IosFeedItem.Above -> AboveLine(item.title, actions.toPlanned)
        is IosFeedItem.Header -> GroupHeader(item.title, item.total, item.total?.let(::spokenAmount))
        is IosFeedItem.Occurrence -> if (item.due) AwaitingRow(item.row, item.place, actions) else ComingRow(item.row, item.place) { actions.openPlanned(item.row.key) }
        is IosFeedItem.Future -> FutureRow(item.row, item.place) { actions.open(item.row.operationId) }
        is IosFeedItem.Operation -> SwipedOperation(item, link, swipes, actions)
        is IosFeedItem.Empty -> EmptyNote(if (item.search) "search_off" else "receipt_long", item.title)
    }
}

@Composable
private fun UncategorizedRow(item: IosFeedItem.Uncategorized, onClick: () -> Unit) {
    val title = uncategorizedCount(item.count)
    GroupCell(RowPlace.Single, Modifier.padding(bottom = 7.dp)) {
        PressableRow(onClick, Modifier.spokenRow("$title, ${spokenAmount(item.total)}", onClick = onClick)) {
            if (!IosTheme.type.huge) Row(Modifier.padding(horizontal = 5.dp)) { MtIcon(MtIcons.UNCATEGORIZED, size = 24.dp, tint = IosTheme.colors.orange) }
            val style = MonetaTheme.roles.body.copy(fontWeight = FontWeight.Medium)
            if (IosTheme.type.large) {
                Column(Modifier.weight(1f)) {
                    WordsText(title, style, IosTheme.colors.label)
                    FittedText(item.total, style.tabular(), IosTheme.colors.secondary)
                }
            } else {
                WordsText(title, style, IosTheme.colors.label, Modifier.weight(1f))
                IosText(item.total, style.tabular(), IosTheme.colors.secondary, maxLines = 1)
            }
            MtIcon("chevron_right", size = 20.dp, tint = IosTheme.colors.tertiary)
        }
    }
}

@Composable
private fun AboveLine(title: String, onClick: () -> Unit) {
    val tint = IosTheme.colors.tint
    Row(
        Modifier
            .padding(horizontal = 20.dp)
            .heightIn(min = 44.dp)
            .clickable(interactionSource = null, indication = null, onClick = onClick)
            .clearAndSetSemantics {
                role = Role.Button
                contentDescription = title
                onClick { onClick(); true }
            },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon("expand_less", size = 20.dp, tint = tint)
        IosText(title, IosTheme.type.subheadline, tint)
    }
}

/** The title and the amount in one line; with a large text the amount goes under the title. */
@Composable
internal fun Amounts(
    modifier: Modifier,
    title: String,
    subtitle: String?,
    amount: String,
    titleColor: Color = IosTheme.colors.label,
    subtitleColor: Color = IosTheme.colors.secondary,
    amountColor: Color = IosTheme.colors.label,
    second: String? = null,
    secondColor: Color = IosTheme.colors.secondary,
    subtitleLines: Int = 1,
) {
    val type = IosTheme.type
    if (type.large) {
        Column(modifier) {
            IosText(title, type.body, titleColor)
            if (subtitle != null) IosText(subtitle, type.subheadline, subtitleColor)
            FittedText(amount, type.body.tabular(), amountColor)
            if (second != null) IosText(second, type.subheadline.tabular(), secondColor)
        }
        return
    }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            IosText(title, type.body, titleColor, maxLines = 2)
            if (subtitle != null) IosText(subtitle, type.subheadline.tabular(), subtitleColor, maxLines = subtitleLines)
        }
        Column(horizontalAlignment = Alignment.End) {
            IosText(amount, type.body.tabular(), amountColor, maxLines = 1)
            if (second != null) IosText(second, type.subheadline.tabular(), secondColor, maxLines = 1)
        }
    }
}

@Composable
private fun SwipedOperation(item: IosFeedItem.Operation, link: ScrollLink, swipes: SwipeState, actions: FeedActions) {
    val row = item.row
    val id = row.operationId
    val repeat = if (row.isDebt) null else remember(id, actions) { RowAction("Повторить", "repeat") { actions.repeat(id) } }
    val delete = remember(id, actions) { RowAction("Удалить", "delete", destructive = true) { actions.delete(id) } }
    GroupCell(item.place, separatorInset = IosMetrics.TextInset) {
        SwipeRow(item.key, link, swipes, leading = repeat, trailing = delete) { onTap ->
            val open = onTap { actions.open(id) }
            PressableRow(open, Modifier.spokenRow(row.spoken(), listOfNotNull(repeat, delete), open)) { OperationContent(row) }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.OperationContent(row: FeedRow) {
    val colors = IosTheme.colors
    Sign(row.avatar)
    Amounts(
        Modifier.weight(1f),
        shortTitle(row.title),
        row.details(),
        amountText(row.amount, row.amountKind),
        titleColor = if (row.isUncategorized) colors.orange else colors.label,
        amountColor = if (row.amountKind.isIncome) colors.income else colors.label,
        second = row.alert ?: row.secondary?.let { "${row.secondaryPrefix}\u00A0${formatAmount(it, AmountSign.None, wholeUnits = row.secondaryPrefix == "≈")}" },
        secondColor = if (row.alert != null) colors.red else colors.secondary,
    )
}

private fun FeedRow.details(): String? =
    (listOf(subtitle).filter { it.isNotEmpty() } + tags.map { "#${it.name}" }).joinToString(" · ").takeIf { it.isNotEmpty() }

private fun FeedRow.spoken(): String =
    listOfNotNull(shortTitle(title), spokenAmount(amountText(amount, amountKind)), details(), alert?.let(::spokenAmount)).joinToString(", ")

@Composable
internal fun Sign(avatar: OperationAvatar) {
    val color = if (avatar is OperationAvatar.Category) avatar.color else CategoryColor.Graphite
    RowAvatar(avatar.iconName, IosTheme.colors.category(color))
}

/** The gap of «27 дек»: the two stay in one line. */
internal val dayAndMonth = Regex("(?<=\\d) ")

/** «Провести» and «Пропустить» are in the sheet it opens, in the menu of the held row and in the actions of VoiceOver. */
@Composable
private fun AwaitingRow(row: PlannedRowUi, place: RowPlace, actions: FeedActions) {
    val late = row.badge.replace(dayAndMonth, "\u00A0").takeIf { row.overdue }
    PlannedRow(
        row.title, listOfNotNull(late, row.subtitle).joinPresent(), row.icon, row.color, amountText(row.amount, row.amountKind), row.amountKind, place,
        { actions.openPlanned(row.key) }, late = row.overdue, actions = dueActions(row, actions),
    )
}

private fun dueActions(row: PlannedRowUi, actions: FeedActions): List<RowAction> = listOf(
    RowAction("Провести", "check") { actions.post(row.key) },
    RowAction("Пропустить", "event_busy") { actions.skip(row.key) },
)

private fun List<String>.joinPresent(): String = filter { it.isNotEmpty() }.joinToString(" · ")

@Composable
private fun ComingRow(row: PlannedRowUi, place: RowPlace, onClick: () -> Unit) =
    PlannedRow(row.title, row.subtitle, row.icon, row.color, amountText(row.amount, row.amountKind), row.amountKind, place, onClick)

@Composable
private fun FutureRow(row: PlannedOperation, place: RowPlace, onClick: () -> Unit) =
    PlannedRow(row.title, row.subtitle, row.icon, CategoryColor.Graphite, amountText(row.amount, row.amountKind), row.amountKind, place, onClick)

@Composable
private fun PlannedRow(
    title: String,
    subtitle: String,
    icon: String,
    color: CategoryColor,
    amount: String,
    kind: AmountKind,
    place: RowPlace,
    onClick: () -> Unit,
    late: Boolean = false,
    actions: List<RowAction> = emptyList(),
) {
    val colors = IosTheme.colors
    GroupCell(place, separatorInset = IosMetrics.TextInset) {
        PressableRow(onClick, Modifier.spokenRow(listOf(shortTitle(title), spokenAmount(amount), subtitle).filter { it.isNotEmpty() }.joinToString(", "), actions, onClick)) {
            RowAvatar(icon, colors.category(color))
            Amounts(
                Modifier.weight(1f), shortTitle(title), subtitle.takeIf { it.isNotEmpty() }, amount,
                subtitleColor = if (late) colors.red else colors.secondary,
                amountColor = if (kind.isIncome) colors.income else colors.secondary,
            )
        }
    }
}
