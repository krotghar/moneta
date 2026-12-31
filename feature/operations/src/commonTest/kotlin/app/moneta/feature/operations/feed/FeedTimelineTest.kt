package app.moneta.feature.operations.feed

import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.OperationAvatar
import app.moneta.core.designsystem.mapping.PlannedRowUi
import app.moneta.core.designsystem.mapping.PlannedSheetUi
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.recurring.OccurrenceKey
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val december1 = LocalDate(2026, 12, 1)
private val december3 = LocalDate(2026, 12, 3)
private val november28 = LocalDate(2026, 11, 28)
private val november29 = LocalDate(2026, 11, 29)
private val horizon = LocalDate(2026, 12, 31)

private val rentSheet = PlannedSheetUi("Аренда", "home", Money(250_000, AMD), AmountKind.Expense, emptyList(), "каждый месяц, 10-го", "", late = false)
private val rentRow = PlannedRowUi(
    key = OccurrenceKey(recurringId, december3),
    title = "Аренда",
    subtitle = "Карта Ameria",
    icon = "home",
    amount = Money(250_000, AMD),
    amountKind = AmountKind.Expense,
    date = december3,
    badge = "ежемесячно",
    actionable = false,
)
private val rentOnDecember3 = FeedItem.Recurring(rentRow, rentSheet)
private val rentTomorrow = FeedItem.Recurring(rentRow.copy(key = OccurrenceKey(recurringId, december1), date = december1), rentSheet)
private val rentToday = FeedItem.Recurring(
    rentRow.copy(key = OccurrenceKey(recurringId, today), date = today, badge = "сегодня", actionable = true),
    rentSheet,
)
private val rentOverdue = FeedItem.Recurring(
    rentRow.copy(key = OccurrenceKey(recurringId, november28), date = november28, badge = "ждёт с 28 ноя", actionable = true),
    rentSheet,
)

private val coffeeRow = FeedRow(
    operationId = OperationId(Uuid.parse("00000000-0000-0000-0000-0000000000f1")),
    title = "Еда / Кафе",
    subtitle = "Карта Ameria",
    mark = null,
    avatar = OperationAvatar.Category("local_cafe", CategoryColor.Graphite),
    amount = Money(1_000, AMD),
    accountAmount = Money(1_000, AMD),
    amountKind = AmountKind.Expense,
    secondary = null,
    secondaryPrefix = "≈",
    tags = emptyList(),
)
private val todayDay = FeedDay(today, "Сегодня, 30 ноября", listOf(coffeeRow))
private val todayWithTotal = FeedDay(today, "Сегодня, 30 ноября", listOf(coffeeRow), total = "−1 000 ֏")
private val yesterdayDay = FeedDay(november29, "Вчера, 29 ноября", listOf(coffeeRow))

class FeedTimelineTest {

    @Test
    fun `WHEN future recurring exists EXPECT days above today in descending order and anchor before tomorrow`() {
        // Prepare
        val expected = listOf(
            FeedItem.Header(december3, "3 декабря, четверг"),
            rentOnDecember3,
            FeedItem.Anchor("Выше — запланированное до 31 декабря · 1"),
            FeedItem.Header(december1, "Завтра, 1 декабря"),
            rentTomorrow,
            FeedItem.Header(today, "Сегодня, 30 ноября"),
            FeedItem.Operation(coffeeRow),
            FeedItem.Header(november29, "Вчера, 29 ноября"),
            FeedItem.Operation(coffeeRow),
        )

        // Do
        val actual = FeedTimelineBuilder.build(listOf(todayDay, yesterdayDay), emptyList(), listOf(rentTomorrow, rentOnDecember3), today, horizon).items

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN future recurring exists EXPECT the list stands on the anchor`() {
        // Prepare
        val expected = 2

        // Do
        val actual = FeedTimelineBuilder.build(listOf(todayDay), emptyList(), listOf(rentTomorrow, rentOnDecember3), today, horizon).anchorIndex

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN occurrences await EXPECT one block above today with the overdue first`() {
        // Prepare
        val expected = listOf(
            FeedItem.Awaiting("Ждут «Провести» · 2", "−20 000 ֏"),
            rentOverdue,
            rentToday,
            FeedItem.Header(today, "Сегодня, 30 ноября"),
            FeedItem.Operation(coffeeRow),
        )

        // Do
        val actual = FeedTimelineBuilder.build(
            listOf(todayDay), emptyList(), listOf(rentToday, rentOverdue), today, horizon, awaitingTotal = "−20 000 ֏",
        ).items

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no tomorrow rows EXPECT anchor before today`() {
        // Prepare
        val expected = listOf(
            FeedItem.Header(december3, "3 декабря, четверг"),
            rentOnDecember3,
            FeedItem.Anchor("Выше — запланированное до 31 декабря · 1"),
            FeedItem.Header(today, "Сегодня, 30 ноября"),
            FeedItem.Operation(coffeeRow),
        )

        // Do
        val actual = FeedTimelineBuilder.build(listOf(todayDay), emptyList(), listOf(rentOnDecember3), today, horizon).items

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only tomorrow is planned EXPECT no anchor and the list starts at the top`() {
        // Prepare
        val expected = 0 to false

        // Do
        val timeline = FeedTimelineBuilder.build(listOf(todayDay), emptyList(), listOf(rentTomorrow), today, horizon)
        val actual = timeline.anchorIndex to timeline.items.any { it is FeedItem.Anchor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only overdue exist EXPECT the block without a today header`() {
        // Prepare
        val expected = listOf(FeedItem.Awaiting("Ждут «Провести» · 1", null), rentOverdue)

        // Do
        val actual = FeedTimelineBuilder.build(emptyList(), emptyList(), listOf(rentOverdue), today, horizon).items

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an operation is dated after the horizon EXPECT the anchor names its date`() {
        // Prepare
        val farOperation = PlannedOperation(
            id = "far",
            date = LocalDate(2027, 2, 1),
            title = "Отпуск",
            subtitle = "",
            icon = "flight",
            badge = "1 фев 2027",
            amount = Money(100_000, AMD),
            amountKind = AmountKind.Expense,
            operationId = OperationId(Uuid.parse("00000000-0000-0000-0000-0000000000f2")),
        )
        val expected = "Выше — запланированное до 1 февраля · 1"

        // Do
        val actual = FeedTimelineBuilder.build(listOf(todayDay), listOf(farOperation), emptyList(), today, horizon).items
            .filterIsInstance<FeedItem.Anchor>().single().title

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN day has a total EXPECT it on the header`() {
        // Prepare
        val expected = listOf(FeedItem.Header(today, "Сегодня, 30 ноября", "−1 000 ֏"), FeedItem.Operation(coffeeRow))

        // Do
        val actual = FeedTimelineBuilder.build(listOf(todayWithTotal), emptyList(), emptyList(), today, horizon).items

        // Check
        assertEquals(expected, actual)
    }
}
