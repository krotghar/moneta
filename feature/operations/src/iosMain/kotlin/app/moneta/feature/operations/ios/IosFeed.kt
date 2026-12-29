package app.moneta.feature.operations.ios

import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.ios.LinkedItem
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.mapping.PlannedRowUi
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.money.Money
import app.moneta.feature.operations.feed.FeedItem
import app.moneta.feature.operations.feed.FilterItem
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

    /** The filters of the feed: [chosen] — an account narrows it, and the cross is shown first. */
    data class Filters(val account: String, val accounts: List<FilterItem<AccountId>>, val chosen: AccountId?) : IosFeedItem {
        override val key = "filters"
        override val height = 46f
    }

    data class Found(val text: String) : IosFeedItem {
        override val key = "found"
        override val height = 28f
    }

    data class PlannedToggle(val count: Int, val open: Boolean) : IosFeedItem {
        override val key = "planned"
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
 * The feed of the iPhone from the shared one: what is planned is folded into one line instead of lying above the anchor,
 * the awaited payments come next, then the days. [search] — the text of the open search field.
 */
internal fun iosFeed(
    content: FeedUiState.Content,
    uncategorized: UncategorizedUiState,
    today: LocalDate,
    plannedOpen: Boolean,
    search: String?,
): List<IosFeedItem> = buildList {
    if (search != null) add(IosFeedItem.Search(search))
    val narrowed = content.filter.isActive
    val total = uncategorized.total
    if (search == null && uncategorized.count > 0 && total != null) {
        add(IosFeedItem.Uncategorized(uncategorized.count, formatAmount(total, AmountSign.Minus)))
    }
    add(IosFeedItem.Filters(content.chips.account, content.menus.accounts, content.filter.accountId))
    val found = content.found
    if (found != null && !content.isEmpty) {
        add(IosFeedItem.Found(listOfNotNull(found.title.replace("Найдено ", "Найдено:\u00A0"), found.amounts).joinToString(" · ")))
    }
    val items = content.timeline.items
    if (!narrowed) addExpected(items, plannedOpen)
    addDays(items, today)
    if (content.isEmpty) add(IosFeedItem.Empty(content.emptyTitle, content.filter.query.isNotBlank()))
}

private fun MutableList<IosFeedItem>.addExpected(items: List<FeedItem>, plannedOpen: Boolean) {
    val coming = items.filter { it is FeedItem.Recurring && !it.row.actionable || it is FeedItem.Future }.asReversed()
    if (coming.isNotEmpty()) {
        add(IosFeedItem.PlannedToggle(coming.size, plannedOpen))
        if (plannedOpen) {
            coming.forEachIndexed { index, item ->
                val place = RowPlace.of(index, coming.size)
                when (item) {
                    is FeedItem.Recurring -> add(IosFeedItem.Occurrence(item.row, place, due = false))
                    is FeedItem.Future -> add(IosFeedItem.Future(item.row, place))
                    else -> Unit
                }
            }
        }
    }
    val awaited = items.filterIsInstance<FeedItem.Recurring>().filter { it.row.actionable }
    if (awaited.isNotEmpty()) {
        val spending = items.filterIsInstance<FeedItem.Awaiting>().firstOrNull()?.total
        add(IosFeedItem.Header("awaiting", "Ждут «Провести»:\u00A0${awaited.size}", spending))
        awaited.forEachIndexed { index, item -> add(IosFeedItem.Occurrence(item.row, RowPlace.of(index, awaited.size), due = true)) }
    }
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

/** «29 декабря» of a coming payment. */
internal fun plannedDate(date: LocalDate): String = RuDates.dayMonth(date)

internal fun amountText(money: Money, kind: AmountKind): String = formatAmount(
    money,
    when (kind) {
        AmountKind.Expense, AmountKind.PlannedExpense -> AmountSign.Minus
        AmountKind.Income, AmountKind.PlannedIncome -> AmountSign.Plus
        AmountKind.Transfer -> AmountSign.None
        AmountKind.Balance -> AmountSign.Auto
    },
)

internal val AmountKind.isIncome: Boolean get() = this == AmountKind.Income || this == AmountKind.PlannedIncome

/** The name of the envelope alone: its group is a level above, in the filter and in the budget. */
internal fun shortTitle(title: String): String = title.substringAfterLast(" / ")
