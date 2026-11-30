package app.moneytracker.core.database

import app.cash.sqldelight.db.SqlDriver
import kotlinx.coroutines.CoroutineDispatcher

interface DatabasePlatform {
    val dispatcher: CoroutineDispatcher
    fun createDriver(): SqlDriver
}
