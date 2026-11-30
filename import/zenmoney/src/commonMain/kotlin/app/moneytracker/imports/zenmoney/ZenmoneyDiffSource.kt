package app.moneytracker.imports.zenmoney

import app.moneytracker.imports.zenmoney.dto.ZenmoneyDiff
import app.moneytracker.imports.zenmoney.model.ZenmoneyToken

interface ZenmoneyDiffSource {
    suspend fun fetchFullDiff(token: ZenmoneyToken): ZenmoneyDiff
}
