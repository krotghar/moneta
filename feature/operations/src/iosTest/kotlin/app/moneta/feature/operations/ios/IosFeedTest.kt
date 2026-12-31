package app.moneta.feature.operations.ios

import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.mapping.PlannedRowUi
import app.moneta.core.designsystem.mapping.PlannedSheetUi
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.feature.operations.feed.FeedChips
import app.moneta.feature.operations.feed.FeedFilter
import app.moneta.feature.operations.feed.FeedItem
import app.moneta.feature.operations.feed.FeedMenus
import app.moneta.feature.operations.feed.FeedTimeline
import app.moneta.feature.operations.feed.FeedUiState
import app.moneta.feature.operations.feed.FilterItem
import app.moneta.feature.operations.feed.FoundLine
import app.moneta.feature.operations.uncategorized.UncategorizedUiState
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

class IosFeedTest {
    private val today = LocalDate(2026, 12, 29)
    private val money = Money(500_000, CurrencyCode("AMD"))
    private val awaited = FeedItem.Recurring(
        PlannedRowUi(OccurrenceKey(RecurringOperationId(Uuid.random()), today), "Бассейн", "Карта", "pool", money, AmountKind.Expense, today, "сегодня", actionable = true),
        PlannedSheetUi("Бассейн", "pool", money, AmountKind.Expense, emptyList(), null, "сегодня", late = false),
    )

    private fun coming(day: Int) = LocalDate(2027, 1, day).let { date ->
        listOf(FeedItem.Header(date, "$day января"), FeedItem.Recurring(awaited.row.copy(key = OccurrenceKey(awaited.row.key.recurringOperationId, date), date = date, actionable = false), awaited.sheet))
    }

    private fun content(filter: FeedFilter, found: FoundLine?, planned: List<FeedItem> = emptyList()) = FeedUiState.Content(
        filter = filter,
        chips = FeedChips("Всё время", "Все счета", "Категория", "Метки"),
        menus = FeedMenus(emptyList(), emptyList(), emptyList(), emptyList()),
        timeline = FeedTimeline(planned + listOf(FeedItem.Awaiting("Ждут", "−5 000 ֏"), awaited), 0),
        isEmpty = false,
        emptyTitle = "Операций по этим фильтрам нет",
        found = found,
    )

    private fun keys(content: FeedUiState.Content) = iosFeed(content, UncategorizedUiState.EMPTY, search = null).map { it.key }

    @Test
    fun `an awaited payment stands before the days`() {
        val actual = keys(content(FeedFilter(), found = null))

        assertEquals(listOf("filters", "awaiting", "occurrence-${awaited.row.key.recurringOperationId.value}-$today"), actual)
    }

    @Test
    fun `a folded block keeps its header with the count and the sum and does not move the place the feed opens at`() {
        val planned = coming(5) + FeedItem.Anchor("Выше")
        val shown = content(FeedFilter(), found = null, planned)

        val open = iosFeed(shown, UncategorizedUiState.EMPTY, search = null)
        val folded = iosFeed(shown, UncategorizedUiState.EMPTY, search = null, awaitingOpen = false)

        val header = folded.filterIsInstance<IosFeedItem.Header>().single { it.key == "awaiting" }
        assertEquals(Triple("Ждут «Провести» · 1", "−5 000 ֏", false), Triple(header.title, header.total, header.expanded))
        assertEquals(open.map { it.key } - "occurrence-${awaited.row.key.recurringOperationId.value}-$today", folded.map { it.key })
        assertEquals(feedAnchor(open), feedAnchor(folded))
    }

    @Test
    fun `planned days lie open above the place the feed opens at`() {
        val planned = coming(12) + coming(5) + FeedItem.Anchor("Выше") + coming(1)
        val rule = awaited.row.key.recurringOperationId.value

        val items = iosFeed(content(FeedFilter(), found = null, planned), UncategorizedUiState.EMPTY, search = null)

        assertEquals(
            listOf(
                "day-2027-01-12", "occurrence-$rule-2027-01-12", "day-2027-01-05", "occurrence-$rule-2027-01-05",
                "filters", "anchor", "day-2027-01-01", "occurrence-$rule-2027-01-01", "awaiting", "occurrence-$rule-$today",
            ),
            items.map { it.key },
        )
        assertEquals("filters", feedAnchor(items))
    }

    @Test
    fun `an open search hides what is planned`() {
        val items = iosFeed(content(FeedFilter(), found = null, coming(5) + FeedItem.Anchor("Выше")), UncategorizedUiState.EMPTY, search = "")

        assertEquals("search" to null, items.first().key to feedAnchor(items))
    }

    @Test
    fun `a filter that finds only an awaited payment says there are no operations`() {
        val actual = keys(content(FeedFilter(accountId = AccountId(Uuid.random())), FoundLine("Найдено 0", null)))

        assertEquals(listOf("filters", "empty"), actual)
    }

    @Test
    fun `the months of older years are in submenus`() {
        val months = listOf(YearMonth(2026, 2), YearMonth(2026, 1), YearMonth(2025, 12)).map { FilterItem(it, it.toString(), section = it.year.toString()) }

        val actual = monthChoices(months, chosen = YearMonth(2026, 1)) {}

        assertEquals(listOf("Всё время" to 0, "2026-02" to 0, "2026-01" to 0, "2025" to 1), actual.map { it.title to it.children.size })
        assertEquals(listOf("2026-01"), actual.filter { it.selected }.map { it.title })
    }

    @Test
    fun `a group is a submenu that starts with the whole group`() {
        val food = CategoryId(Uuid.random())
        val cafe = CategoryId(Uuid.random())
        val cat = CategoryId(Uuid.random())
        val chosen = mutableListOf<CategoryId?>()

        val actual = categoryChoices(listOf(FilterItem(food, "Еда"), FilterItem(cafe, "Кафе", indented = true), FilterItem(cat, "Кот")), null) { chosen += it }
        actual[1].children.forEach { it.run() }

        assertEquals(listOf("Все категории", "Еда", "Кот"), actual.map { it.title })
        assertEquals(listOf<CategoryId?>(food, cafe), chosen)
    }
}
