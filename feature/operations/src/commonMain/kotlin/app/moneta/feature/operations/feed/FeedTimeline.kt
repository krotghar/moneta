package app.moneta.feature.operations.feed

import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.mapping.PlannedRowUi
import app.moneta.core.designsystem.mapping.PlannedSheetUi
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

/** One item of the feed list, in the order it is drawn. */
internal sealed interface FeedItem {
    val key: String

    /** The header of a day. */
    data class Header(val date: LocalDate, val title: String) : FeedItem {
        override val key: String get() = "day-$date"
    }

    /** «Выше — запланированное до 31 декабря · 9»: the list stands here, the planned days lie above. */
    data class Anchor(val title: String) : FeedItem {
        override val key: String get() = "anchor"
    }

    /** An awaited occurrence of a recurring rule; the actions are on the row when `row.actionable`. */
    data class Recurring(val row: PlannedRowUi, val sheet: PlannedSheetUi) : FeedItem {
        override val key: String get() = "occurrence-${row.key.recurringOperationId.value}-${row.key.date}"
    }

    /** An operation dated after today. */
    data class Future(val row: PlannedOperation) : FeedItem {
        override val key: String get() = "future-${row.id}"
    }

    /** A posted operation. */
    data class Operation(val row: FeedRow) : FeedItem {
        override val key: String get() = "operation-${row.operationId.value}"
    }
}

/** [anchorIndex] is where the list stands when opened: the anchor, or the first item when nothing lies above. */
internal data class FeedTimeline(val items: List<FeedItem>, val anchorIndex: Int)

/**
 * The feed as one time line: planned days above «Сегодня» (the farthest first), then «Завтра», then «Сегодня»
 * with the awaited occurrences first, then the past days. Pure: filtering is done by the caller.
 */
internal object FeedTimelineBuilder {

    /**
     * [days] — days with operations up to [today], newest first. [future] — operations dated after today.
     * [recurring] — awaited occurrences (overdue ones included), by date. [horizon] — the day up to which the
     * occurrences were planned.
     */
    fun build(
        days: List<FeedDay>,
        future: List<PlannedOperation>,
        recurring: List<FeedItem.Recurring>,
        today: LocalDate,
        horizon: LocalDate,
    ): FeedTimeline {
        val tomorrow = today.plus(DatePeriod(days = 1))
        val items = mutableListOf<FeedItem>()

        val plannedDates = (recurring.map { it.row.date }.filter { it > today } + future.map { it.date }).distinct().sortedDescending()
        val above = plannedDates.filter { it > tomorrow }
        var aboveRows = 0
        above.forEach { date ->
            aboveRows += addPlannedDay(items, date, today, recurring, future)
        }
        var anchorIndex = 0
        if (aboveRows > 0) {
            val last = maxOf(horizon, plannedDates.first())
            anchorIndex = items.size
            items += FeedItem.Anchor("Выше — запланированное до ${RuDates.dayMonth(last)} · $aboveRows")
        }
        if (tomorrow in plannedDates) addPlannedDay(items, tomorrow, today, recurring, future)

        val due = recurring.filter { it.row.date <= today }
        val todayRows = days.firstOrNull { it.date == today }?.rows.orEmpty()
        if (due.isNotEmpty() || todayRows.isNotEmpty()) {
            items += FeedItem.Header(today, RuDates.dayHeader(today, today))
            // The ones awaited today first, then the overdue ones from the oldest, then the operations of the day.
            items += due.filter { it.row.date == today }
            items += due.filter { it.row.date < today }.sortedBy { it.row.date }
            items += todayRows.map(FeedItem::Operation)
        }
        days.filter { it.date < today }.forEach { day ->
            items += FeedItem.Header(day.date, day.header)
            items += day.rows.map(FeedItem::Operation)
        }
        return FeedTimeline(items, anchorIndex)
    }

    /** Header and rows of a planned day; the number of rows. */
    private fun addPlannedDay(
        items: MutableList<FeedItem>,
        date: LocalDate,
        today: LocalDate,
        recurring: List<FeedItem.Recurring>,
        future: List<PlannedOperation>,
    ): Int {
        val dayRecurring = recurring.filter { it.row.date == date }
        val dayFuture = future.filter { it.date == date }
        val title = if (date == today.plus(DatePeriod(days = 1))) {
            "Завтра, ${RuDates.dayMonth(date)}"
        } else {
            RuDates.dayHeader(date, today)
        }
        items += FeedItem.Header(date, title)
        items += dayRecurring
        items += dayFuture.map(FeedItem::Future)
        return dayRecurring.size + dayFuture.size
    }
}
