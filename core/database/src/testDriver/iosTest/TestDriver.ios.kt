package app.moneta.core.database

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.native.inMemoryDriver
import co.touchlab.sqliter.DatabaseConfiguration

actual fun newTestDriver(foreignKeys: Boolean): SqlDriver =
    inMemoryDriver(MonetaDatabase.Schema, DatabaseConfiguration.Extended(foreignKeyConstraints = foreignKeys))
