package app.moneta.core.database.repository

import app.moneta.core.database.internal.externalRefOf
import app.moneta.core.database.internal.metaOf
import app.moneta.core.database.internal.toBool
import app.moneta.core.database.internal.toUuid
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.database.Category as CategoryRow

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
