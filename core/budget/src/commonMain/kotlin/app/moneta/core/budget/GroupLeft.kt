package app.moneta.core.budget

import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum

/**
 * What is left as the budget shows it: a top category — its own money with all its subcategories, a subcategory — its own.
 * [own] — what is left in each envelope after coverage, so an overspending covered by the group counts once.
 */
fun leftByCategory(own: Map<CategoryId, Money>, categories: Collection<Category>): Map<CategoryId, Money> {
    val parents = categories.mapNotNull { category -> category.parentId?.let { category.id to it } }.toMap()
    val groups = own.entries.groupBy({ parents[it.key] ?: it.key }, { it.value })
    return own + groups.mapValues { (_, left) -> left.sum(left.first().currency) }
}
