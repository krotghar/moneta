package app.moneta.imports.zenmoney

import app.moneta.imports.zenmoney.dto.ZenmoneyDiff
import app.moneta.imports.zenmoney.model.MappedImport
import app.moneta.imports.zenmoney.model.RecurringCandidate
import kotlinx.datetime.LocalDate

interface ZenmoneyMapper {
    fun recurringCandidates(diff: ZenmoneyDiff): List<RecurringCandidate>
    fun map(diff: ZenmoneyDiff, selectedReminderIds: Set<String>, today: LocalDate): MappedImport
}
