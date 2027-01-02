package app.moneta.feature.operations.table.logic

import androidx.compose.ui.graphics.Color
import app.moneta.core.budget.leftByCategory
import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.mapping.CategoryVisual
import app.moneta.core.designsystem.mapping.categoryVisualOf
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.Money
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.entry.logic.CategoryRule
import app.moneta.feature.operations.picker.NO_CATEGORY_TITLE
import app.moneta.feature.operations.picker.logic.CategoryTree

/** The menu of the category cell. */
internal object CategoryMenu {
    const val REFUND = "Возврат"

    /** The sign of the chosen category for the field of a form; grey without one. */
    fun sign(categories: List<Category>, current: CategoryId?): CategoryVisual =
        categories.firstOrNull { it.id == current }?.let { chosen -> categoryVisualOf(chosen, categories.associateBy { it.id }) }
            ?: CategoryVisual(MtIcons.UNCATEGORIZED, CategoryColor.Graphite)

    /**
     * [envelopes] — what is left in the envelopes of the month; a group shows all its money. [colorOf] — the circle of the icon. [noneTitle] — [noCategoryTitle] of the operation.
     */
    fun entries(
        mode: CategoryMode,
        categories: List<Category>,
        current: CategoryId?,
        envelopes: Map<CategoryId, Money>,
        colorOf: (CategoryColor) -> Color? = { null },
        noneTitle: String = NO_CATEGORY_TITLE,
        onPick: (CategoryId?) -> Unit,
    ): List<MtMenuEntry> {
        if (mode == CategoryMode.None) return emptyList()
        val byId = categories.associateBy { it.id }
        val shown = leftByCategory(envelopes, categories)

        fun item(category: Category, group: String = "", heads: Boolean = false): MtMenuEntry.Item {
            val visual = categoryVisualOf(category, byId)
            val left = shown[category.id]
            return MtMenuEntry.Item(
                text = category.name,
                icon = visual.icon,
                trailing = left?.let { formatAmount(it, AmountSign.Auto) },
                keywords = group,
                selected = category.id == current,
                trailingError = left != null && left.amountMinor < 0,
                avatar = colorOf(visual.color),
                indented = group.isNotEmpty(),
                heads = heads,
                // A subcategory named as its group wins the search.
                alias = if (heads) "${category.name}, без подкатегории" else null,
                onClick = { onPick(category.id) },
            )
        }

        /** Categories without subcategories come first: after a group they would look like its part. */
        fun groups(kinds: Set<CategoryKind>): List<MtMenuEntry> {
            val (single, groups) = CategoryTree.build(categories, kinds, "").partition { it.children.isEmpty() }
            return single.map { item(it.parent) } + groups.flatMap { node ->
                listOf(item(node.parent, heads = true)) + node.children.map { item(it, group = node.parent.name) }
            }
        }

        return buildList {
            add(MtMenuEntry.Item(text = noneTitle, icon = "help", selected = current == null, onClick = { onPick(null) }))
            addAll(groups(CategoryRule.allowedKinds(mode)))
            if (mode == CategoryMode.Income) {
                val refunds = groups(setOf(CategoryKind.EXPENSE))
                if (refunds.isNotEmpty()) {
                    add(MtMenuEntry.Header(REFUND))
                    addAll(refunds)
                }
            }
        }
    }
}
