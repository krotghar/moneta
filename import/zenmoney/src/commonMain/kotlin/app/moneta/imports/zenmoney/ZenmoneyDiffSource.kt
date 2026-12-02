package app.moneta.imports.zenmoney

import app.moneta.imports.zenmoney.dto.ZenmoneyDiff
import app.moneta.imports.zenmoney.model.ZenmoneyToken

interface ZenmoneyDiffSource {
    suspend fun fetchFullDiff(token: ZenmoneyToken): ZenmoneyDiff
}
