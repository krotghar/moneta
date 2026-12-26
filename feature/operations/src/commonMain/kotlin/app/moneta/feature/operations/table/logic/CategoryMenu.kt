package app.moneta.feature.operations.table.logic

import androidx.compose.ui.graphics.Color
import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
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
    const val AS_BEFORE = "Как в прошлый раз"
    const val REFUND = "Возврат"

    /**
     * [guess] — the usual category of the payee; not offered when it is the [current] one already. [envelopes] — what is
     * left in the envelopes of the month. [colorOf] — the circle of the icon. [noneTitle] — [noCategoryTitle] of the operation.
     */
    fun entries(
        mode: CategoryMode,
        categories: List<Category>,
        current: CategoryId?,
        guess: Category?,
        envelopes: Map<CategoryId, Money>,
        colorOf: (CategoryColor) -> Color? = { null },
        noneTitle: String = NO_CATEGORY_TITLE,
        onPick: (CategoryId?) -> Unit,
    ): List<MtMenuEntry> {
        if (mode == CategoryMode.None) return emptyList()
        val byId = categories.associateBy { it.id }

        fun item(category: Category, text: String = category.name, group: String = ""): MtMenuEntry.Item {
            val visual = categoryVisualOf(category, byId)
            val left = envelopes[category.id]
            return MtMenuEntry.Item(
                text = text,
                icon = visual.icon,
                trailing = left?.let { formatAmount(it, AmountSign.Auto) },
                keywords = group,
                selected = category.id == current,
                trailingError = left != null && left.amountMinor < 0,
                avatar = colorOf(visual.color),
                onClick = { onPick(category.id) },
            )
        }

        /** Categories without subcategories come first: under a group's header they would look like its part. */
        fun groups(kinds: Set<CategoryKind>): List<MtMenuEntry> {
            val (single, groups) = CategoryTree.build(categories, kinds, "").partition { it.children.isEmpty() }
            return single.map { item(it.parent) } + groups.flatMap { node ->
                val name = node.parent.name
                listOf(MtMenuEntry.Header(name), item(node.parent, "$name, без подкатегории", name)) + node.children.map { item(it, group = name) }
            }
        }

        return buildList {
            if (guess != null && guess.id != current) {
                add(MtMenuEntry.Header(AS_BEFORE))
                // Searched for by its own name only: the name of its group would put it above a category named so.
                add(item(guess))
                add(MtMenuEntry.Divider)
            }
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
