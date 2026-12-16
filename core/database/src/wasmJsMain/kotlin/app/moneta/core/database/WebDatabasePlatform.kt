package app.moneta.core.database

import app.cash.sqldelight.db.SqlDriver
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/** The browser: the driver is opened beforehand ([SqlJsDriver.open] is asynchronous), the page has one thread. */
class WebDatabasePlatform(private val driver: SqlJsDriver) : DatabasePlatform {
    override val dispatcher: CoroutineDispatcher = Dispatchers.Default

    override fun createDriver(): SqlDriver = driver
}
