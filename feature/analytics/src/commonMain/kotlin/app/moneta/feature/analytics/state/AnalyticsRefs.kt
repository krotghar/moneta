package app.moneta.feature.analytics.state

import app.moneta.core.designsystem.component.RowAvatar
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.mapping.categoryPath
import app.moneta.core.designsystem.mapping.categoryVisualOf
import app.moneta.core.designsystem.text.Words
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.tag.Tag
import app.moneta.core.model.tag.TagId

/**
 * Names and avatars of what the reports refer to by id; archived records included. The book puts flows without a
 * category under the service row `CategoryId.UNCATEGORIZED` (named «Uncategorized» in the database): shown as «Без категории».
 */
class AnalyticsRefs(
    categories: List<Category>,
    accounts: List<Account>,
    payees: List<Payee>,
    tags: List<Tag>,
) {
    val categoriesById: Map<CategoryId, Category> = categories.associateBy { it.id }
    val accountsById: Map<AccountId, Account> = accounts.associateBy { it.id }
    val payeesById: Map<PayeeId, Payee> = payees.associateBy { it.id }
    val tags: List<Tag> = tags.sortedBy { it.name.lowercase() }
    val tagsById: Map<TagId, Tag> = tags.associateBy { it.id }

    /** «Кафе»; a subcategory alone — «Рестораны»; without a category — «Без категории». */
    fun categoryName(id: CategoryId?): String =
        id?.takeUnless { it == CategoryId.UNCATEGORIZED }?.let(categoriesById::get)?.name ?: UNCATEGORIZED_NAME

    /** «Кафе / Рестораны» for a subcategory. */
    fun categoryPathName(id: CategoryId?): String =
        id?.takeUnless { it == CategoryId.UNCATEGORIZED }?.let(categoriesById::get)?.let { categoryPath(it, categoriesById) }
            ?: UNCATEGORIZED_NAME

    /** Avatar by `categoryVisualOf`: a subcategory takes its parent's colour and, without its own icon, its icon. */
    fun avatar(id: CategoryId?): RowAvatar {
        val category = id?.takeUnless { it == CategoryId.UNCATEGORIZED }?.let(categoriesById::get) ?: return RowAvatar(UNCATEGORIZED_ICON, CategoryColor.Graphite)
        val visual = categoryVisualOf(category, categoriesById)
        return RowAvatar(visual.icon, visual.color)
    }

    fun accountName(id: AccountId?): String? = id?.let(accountsById::get)?.name

    fun payeeName(id: PayeeId?): String? = id?.let(payeesById::get)?.name

    fun tagName(id: TagId?): String? = id?.let(tagsById::get)?.name

    companion object {
        const val UNCATEGORIZED_NAME = Words.NO_CATEGORY
        const val UNCATEGORIZED_ICON = MtIcons.UNCATEGORIZED
    }
}
