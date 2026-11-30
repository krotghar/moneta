package app.moneytracker.imports.zenmoney

import app.moneytracker.imports.zenmoney.dto.ZenmoneyDiff
import app.moneytracker.imports.zenmoney.model.ImportProgress
import app.moneytracker.imports.zenmoney.model.ImportReport

interface ZenmoneyImporter {
    suspend fun import(
        diff: ZenmoneyDiff,
        selectedReminderIds: Set<String>,
        onProgress: (ImportProgress) -> Unit,
    ): ImportReport

    suspend fun importedReminderIds(): Set<String>
}
