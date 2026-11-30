package app.moneytracker.imports.zenmoney

import app.moneytracker.imports.zenmoney.model.ZenmoneyToken

interface ZenmoneyTokenStore {
    suspend fun read(): ZenmoneyToken?
    suspend fun save(token: ZenmoneyToken)
    suspend fun clear()
}
