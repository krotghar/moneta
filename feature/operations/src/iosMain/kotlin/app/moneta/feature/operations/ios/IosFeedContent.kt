package app.moneta.feature.operations.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.OperationAvatar
import app.moneta.core.designsystem.component.iconName
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.ios.CapsuleButton
import app.moneta.core.designsystem.ios.EmptyNote
import app.moneta.core.designsystem.ios.GroupCell
import app.moneta.core.designsystem.ios.GroupHeader
import app.moneta.core.designsystem.ios.IosAvatar
import app.moneta.core.designsystem.ios.IosMetrics
import app.moneta.core.designsystem.ios.IosText
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.LinkedList
import app.moneta.core.designsystem.ios.MenuAnchor
import app.moneta.core.designsystem.ios.MenuChoice
import app.moneta.core.designsystem.ios.PressableRow
import app.moneta.core.designsystem.ios.RowAction
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.ScrollLink
import app.moneta.core.designsystem.ios.SearchField
import app.moneta.core.designsystem.ios.SfSymbol
import app.moneta.core.designsystem.ios.SwipeRow
import app.moneta.core.designsystem.ios.SwipeState
import app.moneta.core.designsystem.ios.sfSymbolOf
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.designsystem.ios.spokenRow
import app.moneta.core.designsystem.ios.tabular
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.feature.operations.feed.FeedRow
import app.moneta.feature.operations.feed.PlannedOperation
import app.moneta.core.designsystem.mapping.PlannedRowUi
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
    val togglePlanned: () -> Unit,
    val more: () -> Unit,
    val search: (String) -> Unit,
    val closeSearch: () -> Unit,
    val searchTakesFocus: () -> Boolean,
    val account: (AccountId?) -> Unit,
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
    LinkedList(link, items, state = state, menu = { it.menu(actions) }) {
        items(items, key = { it.key }, contentType = { it::class }) { item ->
            FeedItemView(item, link, swipes, actions)
        }
    }
}

private fun IosFeedItem.menu(actions: FeedActions): List<RowAction> = when (this) {
    is IosFeedItem.Operation -> {
        val id = row.operationId
        listOfNotNull(
            RowAction("Изменить", "pencil") { actions.open(id) },
            if (row.isDebt) null else RowAction("Повторить", "repeat") { actions.repeat(id) },
            RowAction("Удалить", "trash", destructive = true) { actions.delete(id) },
        )
    }
    is IosFeedItem.Occurrence -> if (due) {
        listOf(
            RowAction("Провести", "checkmark") { actions.post(row.key) },
            RowAction("Пропустить", "forward.end") { actions.skip(row.key) },
        )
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
            "Название или сумма",
            actions.closeSearch,
            Modifier.padding(horizontal = IosMetrics.Margin).padding(bottom = 12.dp),
            takesFocus = actions.searchTakesFocus,
        )
        is IosFeedItem.Uncategorized -> UncategorizedRow(item, actions.uncategorized)
        is IosFeedItem.Filters -> FilterRow(item, actions.account)
        is IosFeedItem.Found -> IosText(
            item.text,
            IosTheme.type.subheadline.tabular(),
            IosTheme.colors.secondary,
            Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 4.dp).clearAndSetSemantics { contentDescription = spokenAmount(item.text) },
        )
        is IosFeedItem.PlannedToggle -> PlannedToggle(item, actions.togglePlanned)
        is IosFeedItem.Header -> GroupHeader(item.title, item.total, item.total?.let(::spokenAmount))
        is IosFeedItem.Occurrence -> if (item.due) AwaitingRow(item.row, item.place, actions) else ComingRow(item.row, item.place) { actions.openPlanned(item.row.key) }
        is IosFeedItem.Future -> FutureRow(item.row, item.place) { actions.open(item.row.operationId) }
        is IosFeedItem.Operation -> SwipedOperation(item, link, swipes, actions)
        is IosFeedItem.Empty -> EmptyNote(if (item.search) "magnifyingglass" else "list.bullet", item.title)
    }
}

@Composable
private fun UncategorizedRow(item: IosFeedItem.Uncategorized, onClick: () -> Unit) {
    val title = "Без категории:\u00A0${item.count}"
    GroupCell(RowPlace.Single, Modifier.padding(bottom = 12.dp)) {
        PressableRow(onClick, Modifier.spokenRow("$title, ${spokenAmount(item.total)}", onClick = onClick)) {
            Row(Modifier.padding(horizontal = 5.dp)) { SfSymbol("questionmark.circle.fill", 19f, IosTheme.colors.orange) }
            Amounts(Modifier.weight(1f), title, null, item.total, amountColor = IosTheme.colors.secondary)
            SfSymbol("chevron.right", 13f, IosTheme.colors.tertiary, bold = true)
        }
    }
}

@Composable
private fun FilterRow(item: IosFeedItem.Filters, onAccount: (AccountId?) -> Unit) {
    val colors = IosTheme.colors
    val style = IosTheme.type.subheadline
    val height = if (IosTheme.type.large) 44.dp else 34.dp
    val on = item.chosen != null
    val ink = if (on) colors.onTint else colors.label
    val chip = Modifier.clip(CircleShape).background(if (on) colors.tint else colors.fill).heightIn(min = height).padding(horizontal = 12.dp)
    Row(Modifier.padding(horizontal = IosMetrics.Margin).padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (on) {
            Box(
                Modifier.clip(CircleShape).background(colors.fill).size(height)
                    .clickable(interactionSource = null, indication = null) { onAccount(null) }
                    .clearAndSetSemantics {
                        role = Role.Button
                        contentDescription = "Сбросить фильтры"
                        onClick { onAccount(null); true }
                    },
                contentAlignment = Alignment.Center,
            ) { SfSymbol("xmark", 12f, colors.label) }
        }
        val choices = listOf(MenuChoice("Все счета", !on) { onAccount(null) }) +
            item.accounts.map { account -> MenuChoice(account.label, account.value == item.chosen) { onAccount(account.value) } }
        MenuAnchor("Счёт, ${item.account}", choices) {
            Row(chip, horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                IosText(item.account, style, ink, maxLines = 1)
                SfSymbol("chevron.up.chevron.down", 9f, if (on) colors.onTint else colors.secondary, bold = true)
            }
        }
    }
}

@Composable
private fun PlannedToggle(item: IosFeedItem.PlannedToggle, onClick: () -> Unit) {
    val tint = IosTheme.colors.tint
    Row(
        Modifier
            .padding(horizontal = 20.dp)
            .heightIn(min = 44.dp)
            .clickable(interactionSource = null, indication = null, onClick = onClick)
            .clearAndSetSemantics {
                role = Role.Button
                contentDescription = "Запланировано: ${item.count}, ${if (item.open) "развёрнуто" else "свёрнуто"}"
                onClick { onClick(); true }
            },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SfSymbol(if (item.open) "chevron.down" else "chevron.right", 11f, tint, bold = true)
        IosText("Запланировано:\u00A0${item.count}", IosTheme.type.subheadline, tint)
    }
}

/** The title and the amount in one line; with a large text the amount goes under the title. */
@Composable
private fun Amounts(
    modifier: Modifier,
    title: String,
    subtitle: String?,
    amount: String,
    titleColor: Color = IosTheme.colors.label,
    subtitleColor: Color = IosTheme.colors.secondary,
    amountColor: Color = IosTheme.colors.label,
    second: String? = null,
    secondColor: Color = IosTheme.colors.secondary,
) {
    val type = IosTheme.type
    if (type.large) {
        Column(modifier) {
            IosText(title, type.body, titleColor)
            if (subtitle != null) IosText(subtitle, type.subheadline, subtitleColor)
            IosText(amount, type.body.tabular(), amountColor, maxLines = 1)
            if (second != null) IosText(second, type.subheadline.tabular(), secondColor)
        }
        return
    }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            IosText(title, type.body, titleColor, maxLines = 2)
            if (subtitle != null) IosText(subtitle, type.subheadline.tabular(), subtitleColor, maxLines = 1)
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
    val delete = remember(id, actions) { RowAction("Удалить", "trash.fill", destructive = true) { actions.delete(id) } }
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
        titleColor = if (row.isUncategorized()) colors.orange else colors.label,
        amountColor = if (row.amountKind.isIncome) colors.income else colors.label,
        second = row.alert ?: row.secondary?.let { "${row.secondaryPrefix}\u00A0${formatAmount(it, AmountSign.None, wholeUnits = row.secondaryPrefix == "≈")}" },
        secondColor = if (row.alert != null) colors.red else colors.secondary,
    )
}

/** A debt is entered on a screen of its own, which the probe has not. */
private val FeedRow.isDebt: Boolean get() = avatar.iconName == "handshake"

private fun FeedRow.isUncategorized(): Boolean = title == "Без категории" && amountKind == AmountKind.Expense

private fun FeedRow.details(): String? =
    (listOf(subtitle).filter { it.isNotEmpty() } + tags.map { "#${it.name}" }).joinToString(" · ").takeIf { it.isNotEmpty() }

private fun FeedRow.spoken(): String =
    listOfNotNull(shortTitle(title), spokenAmount(amountText(amount, amountKind)), details(), alert?.let(::spokenAmount)).joinToString(", ")

@Composable
private fun Sign(avatar: OperationAvatar) {
    val color = if (avatar is OperationAvatar.Category) avatar.color else CategoryColor.Blue
    IosAvatar(sfSymbolOf(avatar.iconName), IosTheme.colors.category(color))
}

@Composable
private fun AwaitingRow(row: PlannedRowUi, place: RowPlace, actions: FeedActions) {
    val colors = IosTheme.colors
    val amount = amountText(row.amount, row.amountKind)
    val subtitle = if (row.overdue) "$amount · ${row.badge}" else amount
    val post = { actions.post(row.key) }
    val open = { actions.openPlanned(row.key) }
    val large = IosTheme.type.large
    GroupCell(place, separatorInset = IosMetrics.TextInset) {
        Column {
            PressableRow(
                open,
                Modifier.spokenRow(
                    listOf(shortTitle(row.title), spokenAmount(subtitle)).joinToString(", "),
                    listOf(RowAction("Провести", "checkmark", run = post), RowAction("Пропустить", "forward.end") { actions.skip(row.key) }),
                    open,
                ),
            ) {
                IosAvatar(sfSymbolOf(row.icon), colors.category(row.color))
                Column(Modifier.weight(1f)) {
                    IosText(shortTitle(row.title), IosTheme.type.body, colors.label)
                    IosText(subtitle, IosTheme.type.subheadline.tabular(), if (row.overdue) colors.red else colors.secondary)
                }
                if (!large) CapsuleButton("Провести", post, small = true)
            }
            if (large) {
                CapsuleButton("Провести", post, Modifier.fillMaxWidth().padding(start = IosMetrics.TextInset, end = IosMetrics.Margin, bottom = 10.dp), small = true, wide = true)
            }
        }
    }
}

@Composable
private fun ComingRow(row: PlannedRowUi, place: RowPlace, onClick: () -> Unit) {
    val subtitle = listOf(plannedDate(row.date), row.subtitle).filter { it.isNotEmpty() }.joinToString(" · ")
    PlannedRow(row.title, subtitle, row.icon, row.color, amountText(row.amount, row.amountKind), row.amountKind, place, onClick)
}

@Composable
private fun FutureRow(row: PlannedOperation, place: RowPlace, onClick: () -> Unit) =
    PlannedRow(row.title, listOf(plannedDate(row.date), row.subtitle).joinToString(" · "), row.icon, CategoryColor.Graphite, amountText(row.amount, row.amountKind), row.amountKind, place, onClick)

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
) {
    val colors = IosTheme.colors
    GroupCell(place, separatorInset = IosMetrics.TextInset) {
        PressableRow(onClick, Modifier.spokenRow(listOf(shortTitle(title), spokenAmount(amount), subtitle).joinToString(", "), onClick = onClick)) {
            IosAvatar(sfSymbolOf(icon), colors.category(color))
            Amounts(Modifier.weight(1f), shortTitle(title), subtitle, amount, amountColor = if (kind.isIncome) colors.income else colors.secondary)
        }
    }
}
