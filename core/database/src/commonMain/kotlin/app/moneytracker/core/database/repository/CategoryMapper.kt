package app.moneytracker.core.database.repository

import app.moneytracker.core.database.internal.externalRefOf
import app.moneytracker.core.database.internal.metaOf
import app.moneytracker.core.database.internal.toBool
import app.moneytracker.core.database.internal.toUuid
import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.core.database.Category as CategoryRow

internal fun CategoryRow.toDomain(): Category = Category(
    id = CategoryId(id.toUuid()),
    parentId = parent_id?.let { CategoryId(it.toUuid()) },
    name = name,
    kind = CategoryKind.valueOf(kind),
    archived = archived.toBool(),
    isSystem = is_system.toBool(),
    color = color?.toInt(),
    icon = icon,
    externalRef = externalRefOf(external_source, external_id),
    meta = metaOf(created_at, updated_at, deleted_at, author_id),
)
