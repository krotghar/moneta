package app.moneytracker.feature.operations.picker.logic

import app.moneytracker.core.designsystem.mapping.CategoryVisual
import app.moneytracker.core.designsystem.mapping.categoryColorOf
import app.moneytracker.core.model.operation.OperationKind
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

private val categories = listOf(food, cafe, transport, salary, gift, oldCategory, systemCategory)

class PayeeStatsTest {

    @Test
    fun `WHEN expense entry EXPECT category of the latest expense even if a newer income exists`() {
        // Prepare
        val operations = listOf(pizzaTransportExpenseOlder, pizzaSalaryIncomeNewest, pizzaCafeExpense)
        val expected = PayeeItem(pizzaId, "Pizza", cafe, CategoryVisual("category", categoryColorOf(null, foodId)), 3, LocalDate(2026, 11, 20))

        // Do
        val actual = PayeeStats.build(listOf(pizza), operations, categories, OperationKind.EXPENSE).single()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee category is a subcategory without icon EXPECT visual with the parent icon and color`() {
        // Prepare
        val expected = CategoryVisual("restaurant", categoryColorOf(null, foodId))

        // Do
        val actual = PayeeStats.build(listOf(pizza), listOf(pizzaCafeExpense), listOf(food.copy(icon = "restaurant"), cafe), OperationKind.EXPENSE)
            .single().categoryVisual

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no operation of the entry kind EXPECT category of another kind operation that fits the kind`() {
        // Prepare
        val expected = PayeeItem(pizzaId, "Pizza", gift, CategoryVisual("category", categoryColorOf(null, giftId)), 1, LocalDate(2026, 11, 20))

        // Do
        val actual = PayeeStats.build(listOf(pizza), listOf(pizzaGiftIncome), categories, OperationKind.EXPENSE).single()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only operation of another kind has a category of the wrong kind EXPECT no category`() {
        // Prepare
        val expected = PayeeItem(pizzaId, "Pizza", null, null, 1, LocalDate(2026, 11, 20))

        // Do
        val actual = PayeeStats.build(listOf(pizza), listOf(pizzaSalaryIncomeNewest), categories, OperationKind.EXPENSE).single()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payees listed EXPECT latest used first and never used last`() {
        // Prepare
        val operations = listOf(pizzaCafeExpense, bakeryExpenseNoCategory)
        val expected = listOf("bakery", "Pizza", "Zed")

        // Do
        val actual = PayeeStats.build(listOf(zed, pizza, bakery), operations, categories, OperationKind.EXPENSE).map { it.name }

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
        val items = PayeeStats.build(listOf(pizza, bakery, zed), emptyList(), categories, OperationKind.EXPENSE)
        val expected = PayeeListing(isSearch = true, items = items.filter { it.name == "Pizza" })

        // Do
        val actual = PayeeStats.visible(items, "ZZ")

        // Check
        assertEquals(expected, actual)
    }
}
