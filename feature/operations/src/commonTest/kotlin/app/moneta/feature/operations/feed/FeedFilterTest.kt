package app.moneta.feature.operations.feed

import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.recurring.PlannedOccurrence
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperation
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val november = YearMonth(2026, 11)
private val fourthOperationId = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000004"))
private val fifthOperationId = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000005"))
private val foodExpense = Operation(
    id = firstOperationId,
    date = today,
    details = OperationDetails.Expense(cardId, 1_000, foodId, null),
    comment = null,
    tagIds = emptySet(),
    recurringOperationId = null,
    originalPayee = null,
    externalRef = null,
    meta = meta,
)
private val cafeExpenseOfMonth = foodExpense.copy(id = secondOperationId, details = OperationDetails.Expense(cardId, 1_000, cafeId, null))
private val taxiExpense = foodExpense.copy(id = thirdOperationId, details = OperationDetails.Expense(cardId, 1_000, taxiId, null))

private val december3 = LocalDate(2026, 12, 3)
private val rule = RecurringOperation(
    id = recurringId,
    details = OperationDetails.Expense(cardId, 8_000, cafeId, null),
    comment = null,
    rule = RecurrenceRule(LocalDate(2026, 11, 3), null, PeriodUnit.MONTH, 1),
    externalRef = null,
    meta = meta,
)
private val transferRule = rule.copy(details = OperationDetails.Transfer(usdCardId, 100, cardId, 40_000, null))
private val occurrence = PlannedOccurrence(rule, december3)

class FeedFilterTest {

    @Test
    fun `WHEN month with account and tag is converted EXPECT repository filter with month bounds and no category`() {
        // Prepare
        val filter = FeedFilter(november, accountId = cardId, categoryId = foodId, tagId = homeTagId)
        val expected = OperationFilter(
            accountId = cardId,
            tagId = homeTagId,
            from = LocalDate(2026, 11, 1),
            to = LocalDate(2026, 11, 30),
        )

        // Do
        val actual = filter.toOperationFilter()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN filter without month is converted EXPECT repository filter without date bounds`() {
        // Prepare
        val expected = OperationFilter(accountId = cardId)

        // Do
        val actual = FeedFilter(accountId = cardId).toOperationFilter()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN page limit falls inside a day EXPECT the whole day is taken and older days are not`() {
        // Prepare
        val yesterday = LocalDate(2026, 11, 29)
        val operations = listOf(
            foodExpense,
            cafeExpenseOfMonth,
            taxiExpense.copy(date = yesterday),
            foodExpense.copy(id = fourthOperationId, date = yesterday),
            foodExpense.copy(id = fifthOperationId, date = LocalDate(2026, 11, 28)),
        )
        val expected = operations.take(4)

        // Do
        val actual = firstDays(operations, limit = 3)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations fit into the page limit EXPECT all of them`() {
        // Prepare
        val operations = listOf(foodExpense, cafeExpenseOfMonth)

        // Do
        val actual = firstDays(operations, limit = 2)

        // Check
        assertEquals(operations, actual)
    }

    @Test
    fun `WHEN february of a leap year is converted EXPECT last day is the 29th`() {
        // Prepare
        val expected = LocalDate(2028, 2, 29)

        // Do
        val actual = FeedFilter(YearMonth(2028, 2)).toOperationFilter().to

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN parent category is chosen EXPECT its subcategory operations are accepted and others are not`() {
        // Prepare
        val filter = FeedFilter(november, categoryId = foodId)
        val ids = filter.categoryIds(listOf(food, cafe, taxi))
        val expected = listOf(true, true, false)

        // Do
        val actual = listOf(foodExpense, cafeExpenseOfMonth, taxiExpense).map { filter.accepts(it, ids) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN subcategory is chosen EXPECT parent operations are not accepted`() {
        // Prepare
        val filter = FeedFilter(november, categoryId = cafeId)
        val ids = filter.categoryIds(listOf(food, cafe, taxi))
        val expected = listOf(false, true)

        // Do
        val actual = listOf(foodExpense, cafeExpenseOfMonth).map { filter.accepts(it, ids) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN menus are built EXPECT months from the first operation to the current one newest first`() {
        // Prepare
        val expected = listOf("Ноябрь", "Октябрь", "Сентябрь", "Август")

        // Do
        val actual = FeedMenus.build(LocalDate(2026, 8, 15), today, listOf(card), emptySet(), emptyList(), emptyList())
            .months.map { it.label }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there are no operations EXPECT only the current month`() {
        // Prepare
        val expected = listOf(november)

        // Do
        val actual = FeedMenus.build(null, today, listOf(card), emptySet(), emptyList(), emptyList()).months.map { it.value }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN menus are built EXPECT archived account only when it has operations`() {
        // Prepare
        val expected = listOf("Карта Ameria", "Старый счёт")

        // Do
        val actual = FeedMenus.build(null, today, listOf(card, oldAccount), setOf(oldAccountId), emptyList(), emptyList())
            .accounts.map { it.label }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN menus are built EXPECT categories as parents followed by indented children`() {
        // Prepare
        val expected = listOf("Еда" to false, "Кафе" to true, "Зарплата" to false, "Такси" to false)

        // Do
        val actual = FeedMenus.build(null, today, listOf(card), emptySet(), listOf(taxi, cafe, salary, food), emptyList())
            .categories.map { it.label to it.indented }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tag filter is set EXPECT occurrence is not accepted`() {
        // Prepare
        val filter = FeedFilter(tagId = homeTagId)

        // Do
        val actual = filter.accepts(occurrence, null, today)

        // Check
        assertEquals(false, actual)
    }

    @Test
    fun `WHEN account filter is set EXPECT only occurrences of rules that touch that account`() {
        // Prepare
        val filter = FeedFilter(accountId = cardId)
        val expected = listOf(true, false)

        // Do
        val actual = listOf(
            filter.accepts(PlannedOccurrence(transferRule, december3), null, today),
            filter.accepts(PlannedOccurrence(rule.copy(details = OperationDetails.Expense(usdCardId, 8_000, cafeId, null)), december3), null, today),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN parent category is chosen EXPECT occurrence of its subcategory is accepted`() {
        // Prepare
        val filter = FeedFilter(categoryId = foodId)

        // Do
        val actual = filter.accepts(occurrence, filter.categoryIds(listOf(food, cafe)), today)

        // Check
        assertEquals(true, actual)
    }

    @Test
    fun `WHEN month filter is the current month EXPECT only occurrences dated in it`() {
        // Prepare
        val filter = FeedFilter(month = november)
        val expected = listOf(true, false)

        // Do
        val actual = listOf(
            filter.accepts(PlannedOccurrence(rule, LocalDate(2026, 11, 28)), null, today),
            filter.accepts(occurrence, null, today),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month filter is a past month EXPECT no occurrences`() {
        // Prepare
        val filter = FeedFilter(month = YearMonth(2026, 10))

        // Do
        val actual = filter.accepts(PlannedOccurrence(rule, LocalDate(2026, 10, 28)), null, today)

        // Check
        assertEquals(false, actual)
    }
}
