package app.moneta.feature.operations.picker.logic

import app.moneta.core.designsystem.mapping.CategoryVisual
import app.moneta.core.designsystem.mapping.categoryColorOf
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationKind
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val categories = listOf(food, cafe, transport, salary, gift, oldCategory, systemCategory)

private val pizzaTransportToday = Operation(
    OperationId(Uuid.fromLongs(9, 1)), today,
    OperationDetails.Expense(accountId, 100, transportId, pizzaId),
    null, emptySet(), null, null, null, metaEarly,
)
private val pizzaCafeToday = Operation(
    OperationId(Uuid.fromLongs(9, 2)), today,
    OperationDetails.Expense(accountId, 100, cafeId, pizzaId),
    null, emptySet(), null, null, null, metaEarly,
)
private val bakeryTransportToday = Operation(
    OperationId(Uuid.fromLongs(9, 3)), today,
    OperationDetails.Expense(accountId, 100, transportId, bakeryId),
    null, emptySet(), null, null, null, metaEarly,
)
private val bakeryTransport10DaysAgo = Operation(
    OperationId(Uuid.fromLongs(9, 4)), today.minus(DatePeriod(days = 10)),
    OperationDetails.Expense(accountId, 100, transportId, bakeryId),
    null, emptySet(), null, null, null, metaEarly,
)
private val bakeryCafe200DaysAgo = Operation(
    OperationId(Uuid.fromLongs(9, 5)), today.minus(DatePeriod(days = 200)),
    OperationDetails.Expense(accountId, 100, cafeId, bakeryId),
    null, emptySet(), null, null, null, metaEarly,
)
private val bakeryTransport100DaysAgo = Operation(
    OperationId(Uuid.fromLongs(9, 6)), today.minus(DatePeriod(days = 100)),
    OperationDetails.Expense(accountId, 100, transportId, bakeryId),
    null, emptySet(), null, null, null, metaEarly,
)
private val bakeryTwice89DaysAgo = List(2) {
    Operation(
        OperationId(Uuid.fromLongs(9, 10L + it)), today.minus(DatePeriod(days = 89)),
        OperationDetails.Expense(accountId, 100, transportId, bakeryId),
        null, emptySet(), null, null, null, metaEarly,
    )
}
private val bakeryTwice90DaysAgo = List(2) {
    Operation(
        OperationId(Uuid.fromLongs(9, 12L + it)), today.minus(DatePeriod(days = 90)),
        OperationDetails.Expense(accountId, 100, transportId, bakeryId),
        null, emptySet(), null, null, null, metaEarly,
    )
}
private val bakeryTwice91DaysAgo = List(2) {
    Operation(
        OperationId(Uuid.fromLongs(9, 14L + it)), today.minus(DatePeriod(days = 91)),
        OperationDetails.Expense(accountId, 100, transportId, bakeryId),
        null, emptySet(), null, null, null, metaEarly,
    )
}
private val bakeryCafeThrice120DaysAgo = List(3) {
    Operation(
        OperationId(Uuid.fromLongs(9, 20L + it)), today.minus(DatePeriod(days = 120)),
        OperationDetails.Expense(accountId, 100, cafeId, bakeryId),
        null, emptySet(), null, null, null, metaEarly,
    )
}
private val bakeryTransportThrice120DaysAgo = List(3) {
    Operation(
        OperationId(Uuid.fromLongs(9, 30L + it)), today.minus(DatePeriod(days = 120)),
        OperationDetails.Expense(accountId, 100, transportId, bakeryId),
        null, emptySet(), null, null, null, metaEarly,
    )
}
private val pizzaCafeTwice150DaysAgo = List(2) {
    Operation(
        OperationId(Uuid.fromLongs(9, 50L + it)), today.minus(DatePeriod(days = 150)),
        OperationDetails.Expense(accountId, 100, cafeId, pizzaId),
        null, emptySet(), null, null, null, metaEarly,
    )
}
private val zedThrice120DaysAgo = List(3) {
    Operation(
        OperationId(Uuid.fromLongs(9, 40L + it)), today.minus(DatePeriod(days = 120)),
        OperationDetails.Expense(accountId, 100, transportId, zedId),
        null, emptySet(), null, null, null, metaEarly,
    )
}

class PayeeStatsTest {

    @Test
    fun `WHEN expense entry EXPECT category of the latest expense even if a newer income exists`() {
        // Prepare
        val operations = listOf(pizzaTransportExpenseOlder, pizzaSalaryIncomeNewest, pizzaCafeExpense)
        val expected = PayeeItem(pizzaId, "Pizza", cafe, CategoryVisual("category", categoryColorOf(null, foodId)), 3, LocalDate(2026, 11, 20))

        // Do
        val actual = PayeeStats.build(listOf(pizza), operations, categories, OperationKind.EXPENSE, today).single()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee category is a subcategory without icon EXPECT visual with the parent icon and color`() {
        // Prepare
        val expected = CategoryVisual("restaurant", categoryColorOf(null, foodId))

        // Do
        val actual = PayeeStats.build(listOf(pizza), listOf(pizzaCafeExpense), listOf(food.copy(icon = "restaurant"), cafe), OperationKind.EXPENSE, today)
            .single().categoryVisual

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no operation of the entry kind EXPECT category of another kind operation that fits the kind`() {
        // Prepare
        val expected = PayeeItem(pizzaId, "Pizza", gift, CategoryVisual("category", categoryColorOf(null, giftId)), 1, LocalDate(2026, 11, 20))

        // Do
        val actual = PayeeStats.build(listOf(pizza), listOf(pizzaGiftIncome), categories, OperationKind.EXPENSE, today).single()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only operation of another kind has a category of the wrong kind EXPECT no category`() {
        // Prepare
        val expected = PayeeItem(pizzaId, "Pizza", null, null, 1, LocalDate(2026, 11, 20))

        // Do
        val actual = PayeeStats.build(listOf(pizza), listOf(pizzaSalaryIncomeNewest), categories, OperationKind.EXPENSE, today).single()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payees listed with equal frequency EXPECT latest used first and never used last`() {
        // Prepare
        val operations = listOf(pizzaCafeExpense, bakeryExpenseNoCategory)
        val expected = listOf("bakery", "Pizza", "Zed")

        // Do
        val actual = PayeeStats.build(listOf(zed, pizza, bakery), operations, categories, OperationKind.EXPENSE, today).map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category chosen EXPECT payees used with it first, then the rest`() {
        // Prepare
        val operations = listOf(pizzaCafeExpense, bakeryExpenseNoCategory)
        val expected = listOf("Pizza", "bakery", "Zed")

        // Do
        val actual = PayeeStats.build(listOf(zed, bakery, pizza), operations, categories, OperationKind.EXPENSE, today, cafeId).map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN several payees used with the category EXPECT more frequent with it first`() {
        // Prepare
        val operations = listOf(pizzaCafeExpense, pizzaCafeExpenseSecond, bakeryCafeExpense, bakeryExpenseNoCategory) + bakeryTransportExpenses
        val expected = listOf("Pizza", "bakery")

        // Do
        val actual = PayeeStats.build(listOf(pizza, bakery), operations, categories, OperationKind.EXPENSE, today, cafeId).map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no category chosen EXPECT most frequent payee first even if another is more recent`() {
        // Prepare
        val operations = listOf(pizzaCafeExpense, pizzaTransportExpenseOlder, bakeryExpenseNoCategory)
        val expected = listOf("Pizza", "bakery", "Zed")

        // Do
        val actual = PayeeStats.build(listOf(zed, bakery, pizza), operations, categories, OperationKind.EXPENSE, today).map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN frequency and recency are equal EXPECT by name ignoring case`() {
        // Prepare
        val expected = listOf("bakery", "Pizza", "Zed")

        // Do
        val actual = PayeeStats.build(listOf(zed, pizza, bakery), emptyList(), categories, OperationKind.EXPENSE, today).map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category chosen EXPECT category count of each payee`() {
        // Prepare
        val operations = listOf(pizzaCafeExpense, pizzaTransportExpenseOlder, pizzaCafeExpenseSecond, bakeryCafeExpense)
        val expected = mapOf(pizzaId to 2, bakeryId to 1, zedId to 0)

        // Do
        val actual = PayeeStats.build(listOf(pizza, bakery, zed), operations, categories, OperationKind.EXPENSE, today, cafeId)
            .associate { it.id to it.categoryCount }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no query EXPECT recent listing limited to thirty`() {
        // Prepare
        val items = List(31) { PayeeItem(pizzaId, "P$it", null, null, 0, null) }
        val expected = PayeeListing(isSearch = false, items = items.take(30))

        // Do
        val actual = PayeeStats.visible(items, "  ")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN query EXPECT payees containing it ignoring case`() {
        // Prepare
        val items = PayeeStats.build(listOf(pizza, bakery, zed), emptyList(), categories, OperationKind.EXPENSE, today)
        val expected = PayeeListing(isSearch = true, items = items.filter { it.name == "Pizza" })

        // Do
        val actual = PayeeStats.visible(items, "ZZ")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee used more often 89 days ago EXPECT it above the payee used today`() {
        // Prepare
        val operations = bakeryTwice89DaysAgo + pizzaTransportToday
        val expected = listOf("bakery", "Pizza")

        // Do
        val actual = PayeeStats.build(listOf(pizza, bakery), operations, categories, OperationKind.EXPENSE, today).map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee used more often exactly 90 days ago EXPECT it above the payee used today`() {
        // Prepare
        val operations = bakeryTwice90DaysAgo + pizzaTransportToday
        val expected = listOf("bakery", "Pizza")

        // Do
        val actual = PayeeStats.build(listOf(pizza, bakery), operations, categories, OperationKind.EXPENSE, today).map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee used more often 91 days ago EXPECT it below the payee used today`() {
        // Prepare
        val operations = bakeryTwice91DaysAgo + pizzaTransportToday
        val expected = listOf("Pizza", "bakery")

        // Do
        val actual = PayeeStats.build(listOf(pizza, bakery), operations, categories, OperationKind.EXPENSE, today).map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payees without operations in 90 days EXPECT them below by all time frequency even if less recent`() {
        // Prepare
        val operations = zedThrice120DaysAgo + bakeryTransport100DaysAgo + pizzaTransportToday
        val expected = listOf("Pizza", "Zed", "bakery")

        // Do
        val actual = PayeeStats.build(listOf(bakery, zed, pizza), operations, categories, OperationKind.EXPENSE, today).map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category chosen EXPECT payee used with it long ago above payee used recently without it`() {
        // Prepare
        val operations = listOf(bakeryCafe200DaysAgo, pizzaTransportToday)
        val expected = listOf("bakery", "Pizza")

        // Do
        val actual = PayeeStats.build(listOf(pizza, bakery), operations, categories, OperationKind.EXPENSE, today, cafeId).map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category chosen EXPECT payees used with it ordered by frequency with it over 90 days`() {
        // Prepare
        val operations = bakeryCafeThrice120DaysAgo + bakeryTwice89DaysAgo + pizzaCafeToday
        val expected = listOf("Pizza", "bakery")

        // Do
        val actual = PayeeStats.build(listOf(bakery, pizza), operations, categories, OperationKind.EXPENSE, today, cafeId).map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN frequency over 90 days is equal EXPECT latest used first even if less frequent over all time`() {
        // Prepare
        val operations = bakeryTransportThrice120DaysAgo + bakeryTransport10DaysAgo + pizzaTransportToday
        val expected = listOf("Pizza", "bakery")

        // Do
        val actual = PayeeStats.build(listOf(bakery, pizza), operations, categories, OperationKind.EXPENSE, today).map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN frequency over 90 days and last use are equal EXPECT by name ignoring case`() {
        // Prepare
        val operations = listOf(pizzaTransportToday, bakeryTransportToday)
        val expected = listOf("bakery", "Pizza")

        // Do
        val actual = PayeeStats.build(listOf(pizza, bakery), operations, categories, OperationKind.EXPENSE, today).map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category chosen EXPECT payees not used with it ordered by frequency over 90 days`() {
        // Prepare
        val operations = bakeryTwice89DaysAgo + pizzaTransportToday
        val expected = listOf("bakery", "Pizza")

        // Do
        val actual = PayeeStats.build(listOf(pizza, bakery), operations, categories, OperationKind.EXPENSE, today, cafeId).map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category chosen and payees used with it only long ago EXPECT by all time frequency with it`() {
        // Prepare
        val operations = pizzaCafeTwice150DaysAgo + bakeryCafe200DaysAgo + bakeryTransportThrice120DaysAgo
        val expected = listOf("Pizza", "bakery")

        // Do
        val actual = PayeeStats.build(listOf(bakery, pizza), operations, categories, OperationKind.EXPENSE, today, cafeId).map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the operation itself is the latest one EXPECT the category of the one before`() {
        // Prepare
        val operations = listOf(pizzaCafeExpense, pizzaTransportToday)
        val expected = listOf(transport, cafe)

        // Do
        val actual = listOf(null, pizzaTransportToday.id)
            .map { PayeeStats.usualCategory(pizzaId, OperationKind.EXPENSE, operations, categories, except = it) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only other payees have categories EXPECT no usual category`() {
        // Prepare
        val expected = null

        // Do
        val actual = PayeeStats.usualCategory(zedId, OperationKind.EXPENSE, listOf(pizzaCafeExpense, bakeryCafeExpense), categories)

        // Check
        assertEquals(expected, actual)
    }
}
