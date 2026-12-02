package app.moneta.core.model.common

import kotlin.time.Instant

data class RecordMeta(
    val createdAt: Instant,
    val updatedAt: Instant,
    val deletedAt: Instant?,
    val authorId: AuthorId,
)
