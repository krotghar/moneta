package app.moneytracker.imports.zenmoney

import app.moneytracker.imports.zenmoney.dto.ZenmoneyDiff
import app.moneytracker.imports.zenmoney.model.MappedImport
import app.moneytracker.imports.zenmoney.model.RecurringCandidate
import kotlinx.datetime.LocalDate

interface ZenmoneyMapper {
    fun recurringCandidates(diff: ZenmoneyDiff): List<RecurringCandidate>
    fun map(diff: ZenmoneyDiff, selectedReminderIds: Set<String>, today: LocalDate): MappedImport
}
