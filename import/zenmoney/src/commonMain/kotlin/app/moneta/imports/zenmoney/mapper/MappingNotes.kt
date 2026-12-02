package app.moneta.imports.zenmoney.mapper

import app.moneta.imports.zenmoney.model.EntityKind
import app.moneta.imports.zenmoney.model.MappedSkip
import app.moneta.imports.zenmoney.model.SkipReason

internal class MappingNotes {
    val skips = mutableListOf<MappedSkip>()
    var roundedAmounts = 0
    var incompleteLoanTerms = 0
    var ignoredReminderPoints = 0
    var transferTagsAsLabels = 0

    fun skip(entity: EntityKind, reason: SkipReason) {
        skips += MappedSkip(entity, reason)
    }
}
