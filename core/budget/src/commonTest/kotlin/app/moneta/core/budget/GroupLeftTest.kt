package app.moneta.core.budget

import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

class GroupLeftTest {
    private val meta = RecordMeta(Instant.fromEpochMilliseconds(0), Instant.fromEpochMilliseconds(0), null, AuthorId(Uuid.NIL))
    private val food = CategoryId(Uuid.fromLongs(1, 1))
    private val cafe = CategoryId(Uuid.fromLongs(1, 2))
    private val market = CategoryId(Uuid.fromLongs(1, 3))
    private val cat = CategoryId(Uuid.fromLongs(1, 4))
    private val categories = listOf(category(food, null), category(cafe, food), category(market, food), category(cat, null))

    private fun category(id: CategoryId, parent: CategoryId?) = Category(id, parent, "C", CategoryKind.EXPENSE, false, false, null, null, null, meta)

    private fun drams(amount: Long) = Money(amount * 100, CurrencyCode("AMD"))

    @Test
    fun `WHEN a group has no money of its own EXPECT what is left in its subcategories`() {
        // Prepare
        val own = mapOf(food to drams(0), cafe to drams(-10), market to drams(28), cat to drams(5))
        val expected = mapOf(food to drams(18), cafe to drams(-10), market to drams(28), cat to drams(5))

        // Do
        val actual = leftByCategory(own, categories)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing is counted yet EXPECT no money at all`() {
        // Prepare
        val expected = emptyMap<CategoryId, Money>()

        // Do
        val actual = leftByCategory(emptyMap(), categories)

        // Check
        assertEquals(expected, actual)
    }
}
