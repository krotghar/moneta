package app.moneytracker.core.model.category

import app.moneytracker.core.model.common.DomainException
import app.moneytracker.core.model.common.ExternalRef
import app.moneytracker.core.model.common.RecordMeta
import kotlin.jvm.JvmInline
import kotlin.uuid.Uuid

@JvmInline
value class CategoryId(val value: Uuid) {
    companion object {
        val UNCATEGORIZED = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000001"))
    }
}

enum class CategoryKind { EXPENSE, INCOME, BOTH }

data class CategoryInput(
    val parentId: CategoryId?,
    val name: String,
    val kind: CategoryKind,
    val archived: Boolean,
    val color: Int?,
    val icon: String?,
) {
    init {
        if (name.trim().isEmpty()) throw DomainException.InvalidInput("Category name must not be blank")
    }
}

data class Category(
    val id: CategoryId,
    val parentId: CategoryId?,
    val name: String,
    val kind: CategoryKind,
    val archived: Boolean,
    val isSystem: Boolean,
    val color: Int?,
    val icon: String?,
    val externalRef: ExternalRef?,
    val meta: RecordMeta,
)
