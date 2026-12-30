package app.moneta.feature.operations.ios

import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.ios.LinkedItem
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.sign
import app.moneta.core.designsystem.mapping.PlannedRowUi
import app.moneta.core.model.money.Money
import app.moneta.feature.operations.feed.FeedItem
import app.moneta.feature.operations.feed.FeedChips
import app.moneta.feature.operations.feed.FeedFilter
import app.moneta.feature.operations.feed.FeedMenus
import app.moneta.feature.operations.feed.FeedRow
import app.moneta.feature.operations.feed.FeedUiState
import app.moneta.feature.operations.feed.PlannedOperation
import app.moneta.feature.operations.uncategorized.UncategorizedUiState
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

/** A row of the feed on the iPhone, in the order it is drawn. The heights are estimates at the usual text size. */
internal sealed interface IosFeedItem : LinkedItem {

    data class Search(val text: String) : IosFeedItem {
        override val key = "search"
        override val height = 56f
    }

    data class Uncategorized(val count: Int, val total: String) : IosFeedItem {
        override val key = "uncategorized"
        override val height = 64f
    }

    data class Filters(val chips: FeedChips, val menus: FeedMenus, val chosen: FeedFilter) : IosFeedItem {
        override val key = "filters"
        override val height = 46f
    }

    data class Found(val text: String) : IosFeedItem {
        override val key = "found"
        override val height = 28f
    }

    /** The line at the anchor: what is planned lies above. */
    data class Above(val title: String) : IosFeedItem {
        override val key = "anchor"
        override val height = 44f
    }

    data class Header(override val key: String, val title: String, val total: String?) : IosFeedItem {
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

    data class Operation(val row: FeedRow, val place: RowPlace) : IosFeedItem {
        override val key = "operation-${row.operationId.value}"
        override val height = 58f
    }

    data class Empty(val title: String, val search: Boolean) : IosFeedItem {
        override val key = "empty"
        override val height = 380f
    }
}

/**
 * The feed of the iPhone from the shared one: the planned days first, then what the list opens at, see [feedAnchor].
 * [search] — the text of the open search field.
 */
internal fun iosFeed(
    content: FeedUiState.Content,
    uncategorized: UncategorizedUiState,
    today: LocalDate,
    search: String?,
): List<IosFeedItem> = buildList {
    val narrowed = content.filter.isActive
    val items = content.timeline.items
    val anchor = items.indexOfFirst { it is FeedItem.Anchor }
    val plannedShown = !narrowed && search == null
    if (search != null) add(IosFeedItem.Search(search))
    if (plannedShown && anchor > 0) addPlanned(items.subList(0, anchor))
    val total = uncategorized.total
    if (search == null && uncategorized.count > 0 && total != null) {
        add(IosFeedItem.Uncategorized(uncategorized.count, formatAmount(total, AmountSign.Minus)))
    }
    add(IosFeedItem.Filters(content.chips, content.menus, content.filter))
    // Under a filter what is only planned is hidden: without an operation there is nothing to show.
    val empty = if (narrowed) items.none { it is FeedItem.Operation } else content.isEmpty
    val found = content.found
    if (found != null && !empty) {
        add(IosFeedItem.Found(listOfNotNull(found.title.replace("Найдено ", "Найдено:\u00A0"), found.amounts).joinToString(" · ")))
    }
    if (plannedShown) {
        (items.getOrNull(anchor) as? FeedItem.Anchor)?.let { add(IosFeedItem.Above(it.title)) }
        addPlanned(items.subList(anchor + 1, items.size))
    }
    if (!narrowed) addAwaited(items)
    addDays(items, today)
    if (empty) add(IosFeedItem.Empty(content.emptyTitle, content.filter.query.isNotBlank()))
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

private fun MutableList<IosFeedItem>.addAwaited(items: List<FeedItem>) {
    val awaited = items.filterIsInstance<FeedItem.Recurring>().filter { it.row.actionable }
    if (awaited.isEmpty()) return
    val spending = items.filterIsInstance<FeedItem.Awaiting>().firstOrNull()?.total
    add(IosFeedItem.Header("awaiting", "Ждут «Провести»:\u00A0${awaited.size}", spending))
    awaited.forEachIndexed { index, item -> add(IosFeedItem.Occurrence(item.row, RowPlace.of(index, awaited.size), due = true)) }
}

private fun MutableList<IosFeedItem>.addDays(items: List<FeedItem>, today: LocalDate) {
    var index = 0
    while (index < items.size) {
        val header = items[index++] as? FeedItem.Header ?: continue
        val start = index
        while (index < items.size && items[index] is FeedItem.Operation) index++
        val rows = index - start
        if (rows == 0) continue
        add(IosFeedItem.Header(header.key, dayTitle(header.date, today), header.total))
        for (row in 0 until rows) add(IosFeedItem.Operation((items[start + row] as FeedItem.Operation).row, RowPlace.of(row, rows)))
    }
}

/** «Сегодня», «Вчера», «22 декабря, вт», with a year unless it is this one. */
internal fun dayTitle(date: LocalDate, today: LocalDate): String = when {
    date == today -> "Сегодня"
    date == today.minus(DatePeriod(days = 1)) -> "Вчера"
    date.year == today.year -> RuDates.dayWithWeekday(date)
    else -> "${RuDates.dayMonth(date)} ${date.year}, ${RuDates.weekdayShort(date.dayOfWeek)}"
}

internal fun amountText(money: Money, kind: AmountKind): String = formatAmount(money, kind.sign)

internal val AmountKind.isIncome: Boolean get() = this == AmountKind.Income || this == AmountKind.PlannedIncome

/** The name of the envelope alone: its group is a level above, in the filter and in the budget. */
internal fun shortTitle(title: String): String = title.substringAfterLast(" / ")
