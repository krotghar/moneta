package app.moneta.core.database

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import java.util.Properties

actual fun newTestDriver(foreignKeys: Boolean): SqlDriver = JdbcSqliteDriver(
    JdbcSqliteDriver.IN_MEMORY,
    Properties().apply { if (foreignKeys) put("foreign_keys", "true") },
    MonetaDatabase.Schema,
)
