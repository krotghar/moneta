package app.moneytracker.core.database.internal

import app.moneytracker.core.model.common.AuthorId
import app.moneytracker.core.model.common.ExternalRef
import app.moneytracker.core.model.common.ExternalSource
import app.moneytracker.core.model.common.RecordMeta
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal fun LocalDate.toDbDate(): Long = year * 10_000L + (month.ordinal + 1) * 100L + day

internal fun Long.toLocalDate(): LocalDate =
    LocalDate((this / 10_000).toInt(), ((this / 100) % 100).toInt(), (this % 100).toInt())

internal fun YearMonth.toDbMonth(): Long = year * 100L + (month.ordinal + 1)

internal fun Long.toYearMonth(): YearMonth = YearMonth((this / 100).toInt(), (this % 100).toInt())

internal fun Instant.toDbTime(): Long = toEpochMilliseconds()

internal fun Long.toInstant(): Instant = Instant.fromEpochMilliseconds(this)

internal fun Boolean.toDb(): Long = if (this) 1L else 0L

internal fun Long.toBool(): Boolean = this != 0L

internal fun String.toUuid(): Uuid = Uuid.parse(this)

internal fun metaOf(createdAt: Long, updatedAt: Long, deletedAt: Long?, authorId: String): RecordMeta =
    RecordMeta(createdAt.toInstant(), updatedAt.toInstant(), deletedAt?.toInstant(), AuthorId(authorId.toUuid()))

internal fun externalRefOf(source: String?, id: String?): ExternalRef? =
    if (source != null && id != null) ExternalRef(ExternalSource.valueOf(source), id) else null
