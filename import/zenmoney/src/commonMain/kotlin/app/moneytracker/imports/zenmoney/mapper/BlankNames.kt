package app.moneytracker.imports.zenmoney.mapper

import app.moneytracker.imports.zenmoney.dto.ZenmoneyDiff
import app.moneytracker.imports.zenmoney.model.EntityKind
import app.moneytracker.imports.zenmoney.model.SkipReason

/**
 * Drops tags and merchants with a blank title (the domain rejects blank names) and records a skip for each.
 * Records referring to a dropped tag or merchant then behave as if it were unknown.
 */
internal fun ZenmoneyDiff.withoutBlankNames(notes: MappingNotes): ZenmoneyDiff {
    val tags = tag.filter { it.title.isNotBlank() }
    repeat(tag.size - tags.size) { notes.skip(EntityKind.CATEGORY, SkipReason.UNSUPPORTED_SHAPE) }
    val merchants = merchant.filter { it.title.isNotBlank() }
    repeat(merchant.size - merchants.size) { notes.skip(EntityKind.PAYEE, SkipReason.UNSUPPORTED_SHAPE) }
    return copy(tag = tags, merchant = merchants)
}
