package app.moneta.imports.zenmoney

import app.moneta.imports.zenmoney.dto.ZenmoneyDiff
import app.moneta.imports.zenmoney.model.ImportProgress
import app.moneta.imports.zenmoney.model.ImportReport

interface ZenmoneyImporter {
    suspend fun import(
        diff: ZenmoneyDiff,
        selectedReminderIds: Set<String>,
        onProgress: (ImportProgress) -> Unit,
    ): ImportReport

    suspend fun importedReminderIds(): Set<String>
}
