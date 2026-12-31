package app.moneta.feature.operations.ios

import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.ios.LinkedItem
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.sign
import app.moneta.core.designsystem.mapping.PlannedRowUi
import app.moneta.core.designsystem.text.Words
import app.moneta.core.designsystem.text.countLabel
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationId
import app.moneta.feature.operations.feed.FeedItem
import app.moneta.feature.operations.feed.FeedChips
import app.moneta.feature.operations.feed.FeedFilter
import app.moneta.feature.operations.feed.FeedMenus
import app.moneta.feature.operations.feed.FeedRow
import app.moneta.feature.operations.feed.FeedUiState
import app.moneta.feature.operations.feed.PlannedOperation
import app.moneta.feature.operations.uncategorized.UncategorizedUiState

/** A row of the feed on the iPhone, in the order it is drawn. The heights are estimates at the usual text size. */
internal sealed interface IosFeedItem : LinkedItem {

    data class Search(val text: String) : IosFeedItem {
        override val key = "search"
        override val height = 56f
    }

    data class Uncategorized(val count: Int, val total: Money) : IosFeedItem {
        override val key = "uncategorized"
        override val height = 59f
    }

    data class Filters(val chips: FeedChips, val menus: FeedMenus, val chosen: FeedFilter) : IosFeedItem {
        override val key = "filters"
        override val height = 46f
    }

    data class Found(val title: String, val amounts: String?) : IosFeedItem {
        override val key = "found"
        override val height = 47f
    }

    /** The line at the anchor: what is planned lies above. */
    data class Above(val title: String) : IosFeedItem {
        override val key = "anchor"
        override val height = 44f
    }

    /** [expanded] — of the block of the awaited payments, the one that folds; `null` for a day. */
    data class Header(override val key: String, val title: String, val total: String?, val expanded: Boolean? = null) : IosFeedItem {
        override val height = 51f
    }

    /** An expected payment of a rule; [due] — it waits for «Провести». */
    data class Occurrence(val row: PlannedRowUi, val place: RowPlace, val due: Boolean) : IosFeedItem {
        override val key = "occurrence-${row.key.recurringOperationId.value}-${row.key.date}"
        override val height = 58f
    }

    data class Future(val row: PlannedOperation, val place: RowPlace) : IosFeedItem {
        override val key = "future-${row.id}"
        override val height = 58f
    }

    data class Operation(val row: FeedRow, val place: RowPlace, val todo: Boolean = false) : IosFeedItem {
        override val key = "operation-${row.operationId.value}"
        override val height = 58f
    }

    /** [narrowed] — by a filter or by the search. */
    data class Empty(val title: String, val narrowed: Boolean) : IosFeedItem {
        override val key = "empty"
        override val height = 380f
    }
}

/**
 * The feed of the iPhone from the shared one: the planned days first, then what the list opens at, see [feedAnchor].
 * [search] — the text of the open search field; [awaitingOpen] — the block of the awaited payments is not folded.
 */
internal fun iosFeed(
    content: FeedUiState.Content,
    uncategorized: UncategorizedUiState,
    search: String?,
    awaitingOpen: Boolean = true,
): List<IosFeedItem> = buildList {
    val narrowed = content.filter.isActive
    val items = content.timeline.items
    val anchor = items.indexOfFirst { it is FeedItem.Anchor }
    val plannedShown = !narrowed && search == null
    if (search != null) add(IosFeedItem.Search(search))
    if (plannedShown && anchor > 0) addPlanned(items.subList(0, anchor))
    val total = uncategorized.total
    if (search == null && uncategorized.count > 0 && total != null) {
        add(IosFeedItem.Uncategorized(uncategorized.count, total))
    }
    add(IosFeedItem.Filters(content.chips, content.menus, content.filter))
    // Under a filter what is only planned is hidden: without an operation there is nothing to show.
    val empty = if (narrowed) items.none { it is FeedItem.Operation } else content.isEmpty
    val found = content.found
    if (found != null && !empty) {
        add(IosFeedItem.Found(found.title, found.amounts))
    }
    if (plannedShown) {
        (items.getOrNull(anchor) as? FeedItem.Anchor)?.let { add(IosFeedItem.Above(it.title)) }
        addPlanned(items.subList(anchor + 1, items.size))
    }
    if (!narrowed) addAwaited(items, awaitingOpen)
    addDays(items, uncategorized.ids)
    if (empty) add(IosFeedItem.Empty(content.emptyTitle, narrowed))
}

/** The item the list opens at when planned days lie above it. */
internal fun feedAnchor(items: List<IosFeedItem>): String? =
    if (items.first() !is IosFeedItem.Header) null else items.first { it is IosFeedItem.Uncategorized || it is IosFeedItem.Filters }.key

private fun FeedItem.isPlanned(): Boolean = this is FeedItem.Recurring && !row.actionable || this is FeedItem.Future

private fun MutableList<IosFeedItem>.addPlanned(items: List<FeedItem>) {
    items.forEachIndexed { index, header ->
        if (header !is FeedItem.Header) return@forEachIndexed
        val rows = items.subList(index + 1, items.size).takeWhile { it.isPlanned() }
        if (rows.isEmpty()) return@forEachIndexed
        add(IosFeedItem.Header(header.key, header.title, header.total))
        rows.forEachIndexed { row, item ->
            val place = RowPlace.of(row, rows.size)
            when (item) {
                is FeedItem.Recurring -> add(IosFeedItem.Occurrence(item.row, place, due = false))
                is FeedItem.Future -> add(IosFeedItem.Future(item.row, place))
                else -> Unit
            }
        }
    }
}

private fun MutableList<IosFeedItem>.addAwaited(items: List<FeedItem>, open: Boolean) {
    val awaited = items.filterIsInstance<FeedItem.Recurring>().filter { it.row.actionable }
    if (awaited.isEmpty()) return
    val spending = items.filterIsInstance<FeedItem.Awaiting>().firstOrNull()?.total
    add(IosFeedItem.Header("awaiting", countLabel(Words.AWAITING, awaited.size), spending, expanded = open))
    if (!open) return
    awaited.forEachIndexed { index, item -> add(IosFeedItem.Occurrence(item.row, RowPlace.of(index, awaited.size), due = true)) }
}

private fun MutableList<IosFeedItem>.addDays(items: List<FeedItem>, todo: Set<OperationId>) {
    var index = 0
    while (index < items.size) {
        val header = items[index++] as? FeedItem.Header ?: continue
        val start = index
        while (index < items.size && items[index] is FeedItem.Operation) index++
        val rows = index - start
        if (rows == 0) continue
        add(IosFeedItem.Header(header.key, header.title, header.total))
        for (at in 0 until rows) {
            val row = (items[start + at] as FeedItem.Operation).row
            add(IosFeedItem.Operation(row, RowPlace.of(at, rows), todo = row.operationId in todo))
        }
    }
}

internal fun amountText(money: Money, kind: AmountKind): String = formatAmount(money, kind.sign)

internal val AmountKind.isIncome: Boolean get() = this == AmountKind.Income || this == AmountKind.PlannedIncome
