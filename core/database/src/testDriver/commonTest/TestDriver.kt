package app.moneta.core.database

import app.cash.sqldelight.db.SqlDriver

/** An empty in-memory database with the schema: JDBC SQLite on the JVM, sql.js in the browser. */
expect fun newTestDriver(foreignKeys: Boolean = true): SqlDriver
