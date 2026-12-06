package app.moneta.feature.operations.entry.logic

import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val meta = RecordMeta(Instant.fromEpochMilliseconds(1_700_000_000_000), Instant.fromEpochMilliseconds(1_700_000_000_000), null, AuthorId(Uuid.fromLongs(0, 99)))
private fun category(n: Long) = Category(CategoryId(Uuid.fromLongs(5, n)), null, "C$n", CategoryKind.EXPENSE, false, false, null, null, null, meta)
private val c1 = category(1)
private val c2 = category(2)
private val c3 = category(3)
private val c4 = category(4)
private val c5 = category(5)
private val archived = category(9).copy(archived = true)
private val ranked = listOf(c1, c2, c3, c4, c5)
private const val slots = 3

class CategoryGridTest {

    @Test
    fun `WHEN nothing is likely EXPECT the usual order cut to the slots`() {
        // Prepare
        val expected = listOf(c1, c2, c3)

        // Do
        val actual = CategoryGrid.order(ranked, emptyList(), c1, slots)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN categories are likely EXPECT them first and the rest in the usual order without repeats`() {
        // Prepare
        val expected = listOf(c4, c2, c1)

        // Do
        val actual = CategoryGrid.order(ranked, listOf(c4.id, c2.id), c1, slots)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more categories are likely than slots EXPECT the first ones by weight`() {
        // Prepare
        val expected = listOf(c5, c4, c3)

        // Do
        val actual = CategoryGrid.order(ranked, listOf(c5.id, c4.id, c3.id, c2.id), c3, slots)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN selected is among the likely EXPECT the order unchanged`() {
        // Prepare
        val expected = listOf(c4, c1, c2)

        // Do
        val actual = CategoryGrid.order(ranked, listOf(c4.id), c4, slots)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN selected is in the filler EXPECT the order unchanged`() {
        // Prepare
        val expected = listOf(c4, c1, c2)

        // Do
        val actual = CategoryGrid.order(ranked, listOf(c4.id), c2, slots)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN selected is not visible EXPECT it right after the likely and the last usual one pushed out`() {
        // Prepare
        val expected = listOf(c4, c5, c1)

        // Do
        val actual = CategoryGrid.order(ranked, listOf(c4.id), c5, slots)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing is likely and selected is not visible EXPECT it first`() {
        // Prepare
        val expected = listOf(c5, c1, c2)

        // Do
        val actual = CategoryGrid.order(ranked, emptyList(), c5, slots)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN likely fill the slots and selected is not among them EXPECT the last likely one gives way`() {
        // Prepare
        val expected = listOf(c4, c3, c5)

        // Do
        val actual = CategoryGrid.order(ranked, listOf(c4.id, c3.id, c2.id), c5, slots)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN selected is not ranked EXPECT it shown`() {
        // Prepare
        val expected = listOf(c4, archived, c1)

        // Do
        val actual = CategoryGrid.order(ranked, listOf(c4.id), archived, slots)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there is no selected category EXPECT likely first and the usual order after`() {
        // Prepare
        val expected = listOf(c3, c1, c2)

        // Do
        val actual = CategoryGrid.order(ranked, listOf(c3.id), null, slots)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category from the middle is pinned EXPECT it first and the others in the same order`() {
        // Prepare
        val expected = listOf(c3.id, c1.id, c2.id, c4.id)

        // Do
        val actual = CategoryGrid.pin(listOf(c1.id, c2.id, c3.id, c4.id), c3.id, 4)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category outside the grid is pinned EXPECT it first and the last one gone`() {
        // Prepare
        val expected = listOf(c5.id, c1.id, c2.id)

        // Do
        val actual = CategoryGrid.pin(listOf(c1.id, c2.id, c3.id), c5.id, 3)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN first category is pinned EXPECT the order unchanged`() {
        // Prepare
        val expected = listOf(c1.id, c2.id, c3.id)

        // Do
        val actual = CategoryGrid.pin(listOf(c1.id, c2.id, c3.id), c1.id, 3)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN order is pinned EXPECT it as is`() {
        // Prepare
        val expected = listOf(c4, c1, c3)

        // Do
        val actual = CategoryGrid.pinned(ranked, listOf(c4.id, c1.id, c3.id), c4, slots)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN pinned category is gone EXPECT it skipped and the place filled from the ranked`() {
        // Prepare
        val expected = listOf(c4, c1, c2)

        // Do
        val actual = CategoryGrid.pinned(ranked, listOf(c4.id, archived.id, c1.id), c4, slots)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN selected is not ranked EXPECT pinned shows it first`() {
        // Prepare
        val expected = listOf(archived, c1, c2)

        // Do
        val actual = CategoryGrid.pinned(ranked, listOf(archived.id, c1.id, c2.id), archived, slots)

        // Check
        assertEquals(expected, actual)
    }
}
