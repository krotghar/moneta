package app.moneta.feature.operations.entry.logic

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
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val meta = RecordMeta(Instant.fromEpochMilliseconds(1_700_000_000_000), Instant.fromEpochMilliseconds(1_700_000_000_000), null, AuthorId(Uuid.fromLongs(0, 99)))
private val today = LocalDate(2026, 11, 30)
private val fresh = LocalDate(2026, 11, 25)
private val stale = LocalDate(2026, 5, 30)
private val farFuture = LocalDate(2027, 11, 30)
private const val typed = 150_000L

private val cardId = AccountId(Uuid.fromLongs(1, 1))
private val cashId = AccountId(Uuid.fromLongs(1, 2))
private val card = Account(cardId, "Card", AccountType.CARD, AMD, true, false, Money(0, AMD), today, null, null, meta)

private val cafeId = CategoryId(Uuid.fromLongs(2, 1))
private val taxiId = CategoryId(Uuid.fromLongs(2, 2))
private val salaryId = CategoryId(Uuid.fromLongs(2, 3))
private val closedId = CategoryId(Uuid.fromLongs(2, 4))
private val cafe = Category(cafeId, null, "Cafe", CategoryKind.EXPENSE, false, false, null, null, null, meta)
private val taxi = Category(taxiId, null, "Taxi", CategoryKind.EXPENSE, false, false, null, null, null, meta)
private val salary = Category(salaryId, null, "Salary", CategoryKind.INCOME, false, false, null, null, null, meta)
private val closed = Category(closedId, null, "Closed", CategoryKind.EXPENSE, true, false, null, null, null, meta)
private val giftId = CategoryId(Uuid.fromLongs(2, 5))
private val gift = Category(giftId, null, "Gift", CategoryKind.BOTH, false, false, null, null, null, meta)
private val categories = listOf(cafe, taxi, salary, closed, gift)

private val cafeNearby = Operation(
    OperationId(Uuid.fromLongs(3, 1)), fresh, OperationDetails.Expense(cardId, 140_000, cafeId, null),
    null, emptySet(), null, null, null, meta,
)
private val cafeTenPercentAway = Operation(
    OperationId(Uuid.fromLongs(3, 2)), fresh, OperationDetails.Expense(cardId, 135_000, cafeId, null),
    null, emptySet(), null, null, null, meta,
)
private val cafeFar = Operation(
    OperationId(Uuid.fromLongs(3, 3)), fresh, OperationDetails.Expense(cardId, 120_000, cafeId, null),
    null, emptySet(), null, null, null, meta,
)
private val cafeOnCash = Operation(
    OperationId(Uuid.fromLongs(3, 4)), fresh, OperationDetails.Expense(cashId, typed, cafeId, null),
    null, emptySet(), null, null, null, meta,
)
private val taxiFresh = Operation(
    OperationId(Uuid.fromLongs(3, 5)), fresh, OperationDetails.Expense(cardId, typed, taxiId, null),
    null, emptySet(), null, null, null, meta,
)
private val taxiStaleFirst = Operation(
    OperationId(Uuid.fromLongs(3, 6)), stale, OperationDetails.Expense(cardId, typed, taxiId, null),
    null, emptySet(), null, null, null, meta,
)
private val taxiStaleSecond = Operation(
    OperationId(Uuid.fromLongs(3, 7)), stale, OperationDetails.Expense(cardId, typed, taxiId, null),
    null, emptySet(), null, null, null, meta,
)
private val cafeFresh = Operation(
    OperationId(Uuid.fromLongs(3, 8)), fresh, OperationDetails.Expense(cardId, typed, cafeId, null),
    null, emptySet(), null, null, null, meta,
)
private val salaryFresh = Operation(
    OperationId(Uuid.fromLongs(3, 9)), fresh, OperationDetails.Income(cardId, typed, salaryId, null),
    null, emptySet(), null, null, null, meta,
)
private val closedFresh = Operation(
    OperationId(Uuid.fromLongs(3, 10)), fresh, OperationDetails.Expense(cardId, typed, closedId, null),
    null, emptySet(), null, null, null, meta,
)
private val noCategoryFresh = Operation(
    OperationId(Uuid.fromLongs(3, 11)), fresh, OperationDetails.Expense(cardId, typed, null, null),
    null, emptySet(), null, null, null, meta,
)
private val giftExpenseFresh = Operation(
    OperationId(Uuid.fromLongs(3, 14)), fresh, OperationDetails.Expense(cardId, typed, giftId, null),
    null, emptySet(), null, null, null, meta,
)
private val cafeInDollars = Operation(
    OperationId(Uuid.fromLongs(3, 12)), fresh,
    OperationDetails.Expense(cardId, 58_000_000, cafeId, null, Money(typed, USD), ConversionSource.MANUAL),
    null, emptySet(), null, null, null, meta,
)
private val cafeFarFuture = Operation(
    OperationId(Uuid.fromLongs(3, 13)), farFuture, OperationDetails.Expense(cardId, typed, cafeId, null),
    null, emptySet(), null, null, null, meta,
)

class CategorySuggestionTest {

    @Test
    fun `WHEN amount within ten percent of past expenses on the account EXPECT their category`() {
        // Prepare
        val expected = listOf(cafeId)

        // Do
        val actual = CategorySuggestion.likely(typed, AMD, card, CategoryMode.Expense, listOf(cafeNearby), categories, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount differs by more than ten percent EXPECT no likely categories`() {
        // Prepare
        val expected = emptyList<CategoryId>()

        // Do
        val actual = CategorySuggestion.likely(typed, AMD, card, CategoryMode.Expense, listOf(cafeFar), categories, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount is exactly ten percent away EXPECT it still matches`() {
        // Prepare
        val expected = listOf(cafeId)

        // Do
        val actual = CategorySuggestion.likely(typed, AMD, card, CategoryMode.Expense, listOf(cafeTenPercentAway), categories, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN matches are only on another account EXPECT no likely categories`() {
        // Prepare
        val expected = emptyList<CategoryId>()

        // Do
        val actual = CategorySuggestion.likely(typed, AMD, card, CategoryMode.Expense, listOf(cafeOnCash), categories, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two categories match EXPECT both with the heavier one first`() {
        // Prepare
        val expected = listOf(taxiId, cafeId)

        // Do
        val actual = CategorySuggestion.likely(typed, AMD, card, CategoryMode.Expense, listOf(taxiFresh, taxiFresh, cafeFresh), categories, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN matches split evenly between categories EXPECT both likely`() {
        // Prepare
        val expected = listOf(cafeId, taxiId)

        // Do
        val actual = CategorySuggestion.likely(typed, AMD, card, CategoryMode.Expense, listOf(cafeFresh, taxiFresh), categories, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN weights are equal EXPECT order by name`() {
        // Prepare
        val expected = listOf(cafeId, taxiId)

        // Do
        val actual = CategorySuggestion.likely(typed, AMD, card, CategoryMode.Expense, listOf(taxiFresh, cafeFresh), categories, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a category has less than one tenth of the total weight EXPECT it is not likely`() {
        // Prepare
        val expected = listOf(taxiId)

        // Do
        val actual = CategorySuggestion.likely(typed, AMD, card, CategoryMode.Expense, List(10) { taxiFresh } + cafeFresh, categories, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the only match is older than half a year EXPECT it is not likely for its weight below the minimum`() {
        // Prepare
        val expected = emptyList<CategoryId>()

        // Do
        val actual = CategorySuggestion.likely(typed, AMD, card, CategoryMode.Expense, listOf(taxiStaleFirst), categories, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income mode EXPECT only income operations considered`() {
        // Prepare
        val expected = listOf(salaryId)

        // Do
        val actual = CategorySuggestion.likely(typed, AMD, card, CategoryMode.Income, listOf(giftExpenseFresh, salaryFresh), categories, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer mode EXPECT no likely categories`() {
        // Prepare
        val expected = emptyList<CategoryId>()

        // Do
        val actual = CategorySuggestion.likely(typed, AMD, card, CategoryMode.TransferOptional, listOf(cafeFresh), categories, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN matching category is archived EXPECT no likely categories`() {
        // Prepare
        val expected = emptyList<CategoryId>()

        // Do
        val actual = CategorySuggestion.likely(typed, AMD, card, CategoryMode.Expense, listOf(closedFresh), categories, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations have no category EXPECT they do not vote`() {
        // Prepare
        val expected = emptyList<CategoryId>()

        // Do
        val actual = CategorySuggestion.likely(typed, AMD, card, CategoryMode.Expense, listOf(noCategoryFresh), categories, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount typed in a foreign currency EXPECT matched against original amounts in that currency`() {
        // Prepare
        val expected = listOf(cafeId)

        // Do
        val actual = CategorySuggestion.likely(typed, USD, card, CategoryMode.Expense, listOf(taxiFresh, cafeInDollars), categories, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation is dated after today EXPECT it weighs as today's`() {
        // Prepare
        val expected = listOf(cafeId, taxiId)

        // Do
        val actual = CategorySuggestion.likely(typed, AMD, card, CategoryMode.Expense, listOf(cafeFarFuture, taxiFresh), categories, today)

        // Check
        assertEquals(expected, actual)
    }
}
