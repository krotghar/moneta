package app.moneytracker.core.designsystem.mapping

import app.moneytracker.core.designsystem.theme.CategoryColor
import app.moneytracker.core.designsystem.theme.TagColor
import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.core.model.common.AuthorId
import app.moneytracker.core.model.common.RecordMeta
import app.moneytracker.core.model.tag.TagId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val meta = RecordMeta(
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    null,
    AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa")),
)
private val categoryId = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000031"))
private val otherCategoryId = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000032"))
private val tagId = TagId(Uuid.parse("00000000-0000-0000-0000-000000000041"))
private val otherTagId = TagId(Uuid.parse("00000000-0000-0000-0000-000000000042"))

private val parent = Category(categoryId, null, "Жильё", CategoryKind.EXPENSE, false, false, null, null, null, meta)
private val child = Category(otherCategoryId, categoryId, "Интернет", CategoryKind.EXPENSE, false, false, null, null, null, meta)
private val orphan = Category(otherCategoryId, CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000ff")), "Интернет", CategoryKind.EXPENSE, false, false, null, null, null, meta)
private val byId = listOf(parent, child).associateBy { it.id }

private val styledParent = parent.copy(icon = "home", color = 2)
private val styledById = mapOf(styledParent.id to styledParent)
private val bareById = mapOf(parent.id to parent)

class ModelVisualsTest {

    @Test
    fun `WHEN category colour is a slot index EXPECT that slot`() {
        // Prepare
        val expected = CategoryColor.Pink

        // Do
        val actual = categoryColorOf(3, categoryId)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category colour is a green ARGB EXPECT green slot`() {
        // Prepare
        val expected = CategoryColor.Green

        // Do
        val actual = categoryColorOf(0xFF4CAF50.toInt(), categoryId)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category colour is a blue ARGB EXPECT blue slot`() {
        // Prepare
        val expected = CategoryColor.Blue

        // Do
        val actual = categoryColorOf(0xFF2196F3.toInt(), categoryId)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category colour is a red ARGB EXPECT pink slot across the hue wrap`() {
        // Prepare
        val expected = CategoryColor.Pink

        // Do
        val actual = categoryColorOf(0xFFF44336.toInt(), categoryId)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category colour is a grey ARGB EXPECT graphite slot`() {
        // Prepare
        val expected = CategoryColor.Graphite

        // Do
        val actual = categoryColorOf(0xFF9E9E9E.toInt(), categoryId)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category has no colour EXPECT the slot picked from its id`() {
        // Prepare
        val expected = CategoryColor.Blue

        // Do
        val actual = categoryColorOf(null, categoryId)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tag colour is asked twice for one id EXPECT the same slot`() {
        // Prepare
        val expected = tagColorOf(tagId)

        // Do
        val actual = tagColorOf(tagId)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tag colour is asked for a known id EXPECT its slot`() {
        // Prepare
        val expected = TagColor.Green

        // Do
        val actual = tagColorOf(otherTagId)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN icon is null EXPECT fallback icon`() {
        // Prepare
        val expected = "category"

        // Do
        val actual = iconOrFallback(null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN icon is blank EXPECT fallback icon`() {
        // Prepare
        val expected = "category"

        // Do
        val actual = iconOrFallback("")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN icon is not a ligature name EXPECT fallback icon`() {
        // Prepare
        val expected = "category"

        // Do
        val actual = iconOrFallback("Shopping Cart!")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN icon is a ligature name EXPECT it unchanged`() {
        // Prepare
        val expected = "shopping_cart"

        // Do
        val actual = iconOrFallback("shopping_cart")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category has a parent EXPECT parent slash child`() {
        // Prepare
        val expected = "Жильё / Интернет"

        // Do
        val actual = categoryPath(child, byId)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category is top level EXPECT its name`() {
        // Prepare
        val expected = "Жильё"

        // Do
        val actual = categoryPath(parent, byId)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN parent is not in the map EXPECT the category name only`() {
        // Prepare
        val expected = "Интернет"

        // Do
        val actual = categoryPath(orphan, byId)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category is top level EXPECT its own icon and colour`() {
        // Prepare
        val category = styledParent
        val expected = CategoryVisual("home", CategoryColor.Ochre)

        // Do
        val actual = categoryVisualOf(category, styledById)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN subcategory has its own icon EXPECT its icon and the parent's colour`() {
        // Prepare
        val sub = child.copy(icon = "wifi", color = 5)
        val expected = CategoryVisual("wifi", CategoryColor.Ochre)

        // Do
        val actual = categoryVisualOf(sub, styledById)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN subcategory has no icon EXPECT the parent's icon`() {
        // Prepare
        val expected = CategoryVisual("home", CategoryColor.Ochre)

        // Do
        val actual = categoryVisualOf(child, styledById)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN subcategory icon is not a ligature name EXPECT the parent's icon`() {
        // Prepare
        val sub = child.copy(icon = "Wi-Fi!")
        val expected = CategoryVisual("home", CategoryColor.Ochre)

        // Do
        val actual = categoryVisualOf(sub, styledById)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN subcategory icon is the placeholder EXPECT the parent's icon`() {
        // Prepare
        val sub = child.copy(icon = "category")
        val expected = CategoryVisual("home", CategoryColor.Ochre)

        // Do
        val actual = categoryVisualOf(sub, styledById)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN neither subcategory nor parent has an icon EXPECT the fallback icon`() {
        // Prepare
        val expected = CategoryVisual("category", CategoryColor.Blue)

        // Do
        val actual = categoryVisualOf(child, bareById)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN subcategory has an ARGB colour and the parent another EXPECT the parent's colour`() {
        // Prepare
        val sub = child.copy(color = 0xFF4CAF50.toInt())
        val expected = CategoryVisual("home", CategoryColor.Ochre)

        // Do
        val actual = categoryVisualOf(sub, styledById)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN parent has no colour EXPECT the slot picked from the parent id`() {
        // Prepare
        val sub = child.copy(color = 5)
        val expected = CategoryVisual("category", CategoryColor.Blue)

        // Do
        val actual = categoryVisualOf(sub, bareById)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN parent is not in the map EXPECT the subcategory's own icon and colour`() {
        // Prepare
        val lost = orphan.copy(icon = "wifi", color = 5)
        val expected = CategoryVisual("wifi", CategoryColor.Teal)

        // Do
        val actual = categoryVisualOf(lost, styledById)

        // Check
        assertEquals(expected, actual)
    }
}
