package app.moneta.core.database

import app.cash.sqldelight.db.SqlDriver

// karma.config.d/sql-js.js loads sql.js before the first test.
actual fun newTestDriver(foreignKeys: Boolean): SqlDriver = SqlJsDriver.create(loadedSqlJs()).also {
    if (!foreignKeys) it.execute(null, "PRAGMA foreign_keys = OFF", 0)
}

private fun loadedSqlJs(): JsAny = js("globalThis.monetaTestSqlJs")
