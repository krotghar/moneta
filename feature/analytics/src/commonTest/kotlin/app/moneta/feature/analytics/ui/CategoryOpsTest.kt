package app.moneta.feature.analytics.ui

import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.AnalyticsInput
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.budget.RateTable
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.tag.TagId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val meta = RecordMeta(
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    null,
    AuthorId(Uuid.fromLongs(0, 1)),
)
private val card = AccountId(Uuid.fromLongs(0, 11))
private val cafe = CategoryId(Uuid.fromLongs(0, 31))
private val restaurants = CategoryId(Uuid.fromLongs(0, 32))
private val coffee = CategoryId(Uuid.fromLongs(0, 33))
private val taxi = CategoryId(Uuid.fromLongs(0, 34))
private val guests = TagId(Uuid.fromLongs(0, 41))

private val november = AnalyticsPeriod.Month(YearMonth(2026, 11))
private val october = AnalyticsPeriod.Month(YearMonth(2026, 10))

private val restaurantNovember2 = OperationId(Uuid.fromLongs(0, 101))
private val cafeNovember5 = OperationId(Uuid.fromLongs(0, 102))
private val taxiNovember6 = OperationId(Uuid.fromLongs(0, 103))
private val coffeeNovember10 = OperationId(Uuid.fromLongs(0, 104))
private val restaurantOctober20 = OperationId(Uuid.fromLongs(0, 105))

private val expense = Operation(
    restaurantNovember2, LocalDate(2026, 11, 2), OperationDetails.Expense(card, 3_000, restaurants, null),
    null, emptySet(), null, null, null, meta,
)

private val book = AnalyticsBook.build(
    AnalyticsInput(
        mainCurrency = AMD,
        budgetStartMonth = YearMonth(2026, 9),
        accounts = listOf(Account(card, "Card", AccountType.CARD, AMD, true, false, Money(0, AMD), LocalDate(2026, 1, 1), null, null, meta)),
        categories = listOf(
            Category(CategoryId.UNCATEGORIZED, null, "Uncategorized", CategoryKind.EXPENSE, false, true, null, null, null, meta),
            Category(cafe, null, "Cafe", CategoryKind.EXPENSE, false, false, null, null, null, meta),
            Category(restaurants, cafe, "Restaurants", CategoryKind.EXPENSE, false, false, null, null, null, meta),
            Category(coffee, cafe, "Coffee", CategoryKind.EXPENSE, false, false, null, null, null, meta),
            Category(taxi, null, "Taxi", CategoryKind.EXPENSE, false, false, null, null, null, meta),
        ),
        operations = listOf(
            expense,
            expense.copy(id = cafeNovember5, date = LocalDate(2026, 11, 5), details = OperationDetails.Expense(card, 1_000, cafe, null)),
            expense.copy(id = taxiNovember6, date = LocalDate(2026, 11, 6), details = OperationDetails.Expense(card, 2_000, taxi, null)),
            expense.copy(
                id = coffeeNovember10, date = LocalDate(2026, 11, 10),
                details = OperationDetails.Expense(card, 1_500, coffee, null), tagIds = setOf(guests),
            ),
            expense.copy(id = restaurantOctober20, date = LocalDate(2026, 10, 20)),
        ),
        allocations = emptyList(),
        recurringOperations = emptyList(),
        hiddenPatterns = emptySet(),
        rates = RateTable(emptyList(), AMD),
        today = LocalDate(2026, 11, 18),
    ),
)

class CategoryOpsTest {

    @Test
    fun `WHEN nothing is picked EXPECT the operations of the category and its subcategories in the period`() {
        // Prepare
        val expected = listOf(coffeeNovember10, cafeNovember5, restaurantNovember2)

        // Do
        val actual = categoryReport(book, cafe, november, CategoryParams()).ops.flows.map { it.operationId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a subcategory is picked EXPECT only its operations`() {
        // Prepare
        val params = CategoryParams(pick = restaurants, pickedIn = november)
        val expected = listOf(restaurantNovember2)

        // Do
        val actual = categoryReport(book, cafe, november, params).ops.flows.map { it.operationId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the category itself is picked EXPECT only the operations without a subcategory`() {
        // Prepare
        val params = CategoryParams(pick = cafe, pickedIn = november)
        val expected = listOf(cafeNovember5)

        // Do
        val actual = categoryReport(book, cafe, november, params).ops.flows.map { it.operationId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the pick was made in another period EXPECT the whole category`() {
        // Prepare
        val params = CategoryParams(pick = restaurants, pickedIn = october)
        val expected = listOf(coffeeNovember10, cafeNovember5, restaurantNovember2)

        // Do
        val actual = categoryReport(book, cafe, november, params).ops.flows.map { it.operationId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the screen has a tag EXPECT only the operations with it`() {
        // Prepare
        val params = CategoryParams(tagId = guests)
        val expected = listOf(coffeeNovember10)

        // Do
        val actual = categoryReport(book, cafe, november, params).ops.flows.map { it.operationId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a subcategory is tapped EXPECT it picked in the current period`() {
        // Prepare
        val params = CategoryParams(tagId = guests)
        val expected = CategoryParams(tagId = guests, pick = coffee, pickedIn = november)

        // Do
        val actual = params.toggle(coffee, november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the picked subcategory is tapped again EXPECT the pick dropped`() {
        // Prepare
        val params = CategoryParams(tagId = guests, pick = coffee, pickedIn = november)
        val expected = CategoryParams(tagId = guests)

        // Do
        val actual = params.toggle(coffee, november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a subcategory picked in another period is tapped EXPECT it picked anew`() {
        // Prepare
        val params = CategoryParams(pick = coffee, pickedIn = october)
        val expected = CategoryParams(pick = coffee, pickedIn = november)

        // Do
        val actual = params.toggle(coffee, november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a month has no operations EXPECT the note names the month`() {
        // Prepare
        val expected = "В ноябре трат в «Кафе» не было"

        // Do
        val actual = noCategoryOpsText(november, "Кафе")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a longer period has no operations EXPECT the note says the period`() {
        // Prepare
        val expected = "За период трат в «Кафе» не было"

        // Do
        val actual = noCategoryOpsText(AnalyticsPeriod.Year(2026), "Кафе")

        // Check
        assertEquals(expected, actual)
    }
}
