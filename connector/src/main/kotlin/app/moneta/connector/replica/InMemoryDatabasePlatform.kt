package app.moneta.connector.replica

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import java.util.Properties

internal class InMemoryDatabasePlatform : DatabasePlatform {
    // У базы в памяти одно соединение и одна транзакция на всех: доступ только по очереди.
    override val dispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)

    // JdbcSqliteDriver.IN_MEMORY ("jdbc:sqlite:") — это временный файл на диске, нужен именно `:memory:`.
    override fun createDriver(): SqlDriver =
        JdbcSqliteDriver("jdbc:sqlite::memory:", Properties().apply { put("foreign_keys", "true") }, MonetaDatabase.Schema)
}
