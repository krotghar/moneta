package app.moneta.imports.zenmoney

import app.moneta.imports.zenmoney.model.ZenmoneyToken

interface ZenmoneyTokenStore {
    suspend fun read(): ZenmoneyToken?
    suspend fun save(token: ZenmoneyToken)
    suspend fun clear()
}
