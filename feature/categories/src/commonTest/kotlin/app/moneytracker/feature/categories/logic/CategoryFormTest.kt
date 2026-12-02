package app.moneytracker.feature.categories.logic

import app.moneytracker.core.model.category.CategoryInput
import app.moneytracker.core.model.category.CategoryKind
import kotlin.test.Test
import kotlin.test.assertEquals

private val categories = listOf(food, cafe, salary, gift)

class CategoryFormTest {

    @Test
    fun `WHEN top level form is filled EXPECT category input with trimmed name and the chosen slot colour`() {
        // Prepare
        val form = CategoryForm(" Snacks ", CategoryKind.EXPENSE, null, 3, "restaurant", archived = true)
        val expected = CategoryFormResult.Valid(CategoryInput(null, "Snacks", CategoryKind.EXPENSE, true, 3, "restaurant"))

        // Do
        val actual = form.validate(categories)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN subcategory form is filled EXPECT category input without colour`() {
        // Prepare
        val form = CategoryForm("Snacks", CategoryKind.EXPENSE, foodId, 3, "restaurant")
        val expected = CategoryFormResult.Valid(CategoryInput(foodId, "Snacks", CategoryKind.EXPENSE, false, null, "restaurant"))

        // Do
        val actual = form.validate(categories)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN name is blank EXPECT no name error`() {
        // Prepare
        val expected = CategoryFormResult.Invalid(CategoryFormError.NoName)

        // Do
        val actual = CategoryForm(name = "  ").validate(categories)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category is its own parent EXPECT parent is self error`() {
        // Prepare
        val expected = CategoryFormResult.Invalid(CategoryFormError.ParentIsSelf)

        // Do
        val actual = CategoryForm(name = "Food", parentId = foodId).validate(categories, editing = foodId)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN parent is a subcategory EXPECT parent not allowed error`() {
        // Prepare
        val expected = CategoryFormResult.Invalid(CategoryFormError.ParentNotAllowed)

        // Do
        val actual = CategoryForm(name = "Deep", parentId = cafeId).validate(categories)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN parent kind differs EXPECT parent not allowed error`() {
        // Prepare
        val expected = CategoryFormResult.Invalid(CategoryFormError.ParentNotAllowed)

        // Do
        val actual = CategoryForm(name = "Bonus", kind = CategoryKind.EXPENSE, parentId = salaryId).validate(categories)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN parent covers both kinds EXPECT it is allowed`() {
        // Prepare
        val expected = CategoryFormResult.Valid(CategoryInput(giftId, "Toy", CategoryKind.EXPENSE, false, null, null))

        // Do
        val actual = CategoryForm(name = "Toy", kind = CategoryKind.EXPENSE, parentId = giftId).validate(categories)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN parent candidates listed EXPECT only top level same kind categories except the edited one`() {
        // Prepare
        val expected = listOf(gift)

        // Do
        val actual = CategoryForm.parentCandidates(categories, CategoryKind.EXPENSE, editing = foodId)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category keeps its existing archived parent EXPECT the form is valid`() {
        // Prepare
        val form = CategoryForm(name = "Cafe", kind = CategoryKind.EXPENSE, parentId = oldId)
        val expected = CategoryFormResult.Valid(CategoryInput(oldId, "Cafe", CategoryKind.EXPENSE, false, null, null))

        // Do
        val actual = form.validate(categories + oldCategory, originalParentId = oldId)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category moves to a new incompatible parent EXPECT parent not allowed error`() {
        // Prepare
        val form = CategoryForm(name = "Cafe", kind = CategoryKind.EXPENSE, parentId = salaryId)
        val expected = CategoryFormResult.Invalid(CategoryFormError.ParentNotAllowed)

        // Do
        val actual = form.validate(categories + oldCategory, originalParentId = oldId)

        // Check
        assertEquals(expected, actual)
    }
}
