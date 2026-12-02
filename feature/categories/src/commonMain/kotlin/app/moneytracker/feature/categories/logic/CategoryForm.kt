package app.moneytracker.feature.categories.logic

import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.category.CategoryInput
import app.moneytracker.core.model.category.CategoryKind

/** The generic icon: for a subcategory it means "not chosen" (the parent's icon is drawn). */
const val PLACEHOLDER_ICON = "category"

/** Icons offered in the category form (Material Symbols names). */
val CategoryIcons: List<String> = listOf(
    "shopping_cart", "restaurant", "local_cafe", "local_taxi", "directions_car", "local_gas_station",
    "home", "bolt", "wifi", "medication", "subscriptions", "sports_esports", "checkroom", "pets",
    "school", "flight", "beach_access", "redeem", "payments", "work", "savings", "percent",
    "fitness_center", "child_care", "celebration", "build", "phone_iphone", "local_hospital",
    "theaters", "menu_book", "volunteer_activism", PLACEHOLDER_ICON,
)

const val CATEGORY_COLOR_SLOTS = 8

enum class CategoryFormError(val text: String) {
    NoName("Введите название"),
    ParentIsSelf("Категория не может быть подкатегорией самой себя"),
    ParentNotAllowed("Родитель должен быть категорией верхнего уровня того же вида"),
}

sealed interface CategoryFormResult {
    data class Valid(val input: CategoryInput) : CategoryFormResult
    data class Invalid(val error: CategoryFormError) : CategoryFormResult
}

data class CategoryForm(
    val name: String = "",
    val kind: CategoryKind = CategoryKind.EXPENSE,
    val parentId: CategoryId? = null,
    /** Index of the `cat-1…8` slot. */
    val colorIndex: Int = 0,
    /** The chosen icon; null while none is chosen (a subcategory then draws its parent's). */
    val icon: String? = null,
    val archived: Boolean = false,
) {
    /**
     * [editing] is the id of the category being edited (it cannot be its own parent); [categories] are all
     * categories, the parent is looked up there. [originalParentId] is the parent the category already has:
     * an existing link is kept even if the parent is archived or of another kind (after an import), a new one
     * must be allowed.
     */
    fun validate(
        categories: List<Category>,
        editing: CategoryId? = null,
        originalParentId: CategoryId? = null,
    ): CategoryFormResult {
        if (name.isBlank()) return CategoryFormResult.Invalid(CategoryFormError.NoName)
        if (parentId != null) {
            if (parentId == editing) return CategoryFormResult.Invalid(CategoryFormError.ParentIsSelf)
            val parent = categories.firstOrNull { it.id == parentId }
            if (parent == null || (parentId != originalParentId && !isAllowedParent(parent, kind))) {
                return CategoryFormResult.Invalid(CategoryFormError.ParentNotAllowed)
            }
        }
        return CategoryFormResult.Valid(
            CategoryInput(
                parentId = parentId,
                name = name.trim(),
                kind = kind,
                archived = archived,
                color = if (parentId == null) colorIndex.coerceIn(0, CATEGORY_COLOR_SLOTS - 1) else null,
                icon = icon,
            ),
        )
    }

    companion object {
        /** A parent is a top-level, non-system category whose kind is the same or covers both. */
        fun isAllowedParent(parent: Category, kind: CategoryKind): Boolean =
            parent.parentId == null && !parent.isSystem && (parent.kind == kind || parent.kind == CategoryKind.BOTH)

        fun parentCandidates(
            categories: List<Category>,
            kind: CategoryKind,
            editing: CategoryId?,
            keep: CategoryId? = null,
        ): List<Category> =
            categories
                .filter { it.id == keep || (!it.archived && it.id != editing && isAllowedParent(it, kind)) }
                .sortedBy { it.name.lowercase() }
    }
}
