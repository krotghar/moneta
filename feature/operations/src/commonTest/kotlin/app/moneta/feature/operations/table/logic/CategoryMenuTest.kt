package app.moneta.feature.operations.table.logic

import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.feed.AMD
import app.moneta.feature.operations.feed.cafe
import app.moneta.feature.operations.feed.cafeId
import app.moneta.feature.operations.feed.food
import app.moneta.feature.operations.feed.foodId
import app.moneta.feature.operations.feed.salary
import app.moneta.feature.operations.feed.taxi
import app.moneta.feature.operations.feed.taxiId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val oldCategory = taxi.copy(id = CategoryId(Uuid.fromLongs(8, 1)), name = "Старое", archived = true)
private val systemCategory = taxi.copy(id = CategoryId.UNCATEGORIZED, name = "Служебная", isSystem = true)
private val categories = listOf(food, cafe, taxi, salary, oldCategory, systemCategory)

class CategoryMenuTest {

    private fun entries(
        mode: CategoryMode,
        current: CategoryId? = null,
        guess: Category? = null,
        envelopes: Map<CategoryId, Money> = emptyMap(),
        onPick: (CategoryId?) -> Unit = {},
    ) = CategoryMenu.entries(mode, categories, current, guess, envelopes, onPick = onPick)

    private fun texts(entries: List<MtMenuEntry>) = entries.map {
        when (it) {
            is MtMenuEntry.Item -> it.text
            is MtMenuEntry.Header -> "# ${it.text}"
            MtMenuEntry.Divider -> "-"
        }
    }

    @Test
    fun `WHEN operation is an expense EXPECT groups with their own line, archived, system and income ones hidden`() {
        // Prepare
        val expected = listOf("Без категории", "Такси", "# Еда", "Еда, без подкатегории", "Кафе")

        // Do
        val actual = texts(entries(CategoryMode.Expense))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation is an income EXPECT income categories and then expense ones as a refund`() {
        // Prepare
        val expected = listOf("Без категории", "Зарплата", "# Возврат", "Такси", "# Еда", "Еда, без подкатегории", "Кафе")

        // Do
        val actual = texts(entries(CategoryMode.Income))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee has a usual category EXPECT it first, unless it is the current one`() {
        // Prepare
        val expected = listOf("# Как в прошлый раз", "Кафе", "-") to listOf("Без категории", "Такси", "# Еда")

        // Do
        val actual = texts(entries(CategoryMode.Expense, current = taxiId, guess = cafe)).take(3) to
            texts(entries(CategoryMode.Expense, current = cafeId, guess = cafe)).take(3)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelopes are known EXPECT what is left at the right, below zero in red`() {
        // Prepare
        val below = Money(-120_000, AMD)
        val left = Money(500_000, AMD)
        val expected = listOf(
            Triple("Без категории", null, false),
            Triple("Такси", null, false),
            Triple("Еда, без подкатегории", formatAmount(left, AmountSign.Auto), false),
            Triple("Кафе", formatAmount(below, AmountSign.Auto), true),
        )

        // Do
        val actual = entries(CategoryMode.Expense, envelopes = mapOf(foodId to left, cafeId to below))
            .filterIsInstance<MtMenuEntry.Item>().map { Triple(it.text, it.trailing, it.trailingError) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN group name is searched EXPECT its subcategories found by it`() {
        // Prepare
        val expected = mapOf("Без категории" to "", "Такси" to "", "Еда, без подкатегории" to "Еда", "Кафе" to "Еда")

        // Do
        val actual = entries(CategoryMode.Expense).filterIsInstance<MtMenuEntry.Item>().associate { it.text to it.keywords }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN lines are clicked EXPECT their categories picked and the current one marked`() {
        // Prepare
        val picked = mutableListOf<CategoryId?>()
        val expected = listOf(null, taxiId, foodId, cafeId) to listOf("Кафе")

        // Do
        val items = entries(CategoryMode.Expense, current = cafeId, onPick = { picked += it }).filterIsInstance<MtMenuEntry.Item>()
        items.forEach { it.onClick() }
        val actual = picked.toList() to items.filter { it.selected }.map { it.text }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation has no category at all EXPECT no menu`() {
        // Prepare
        val expected = emptyList<MtMenuEntry>()

        // Do
        val actual = entries(CategoryMode.None)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the usual category is offered EXPECT it found by its own name and not by its group`() {
        // Prepare
        val expected = listOf("Кафе" to "", "Кафе" to "Еда")

        // Do
        val actual = entries(CategoryMode.Expense, guess = cafe).filterIsInstance<MtMenuEntry.Item>()
            .filter { it.text == "Кафе" }.map { it.text to it.keywords }

        // Check
        assertEquals(expected, actual)
    }
}
