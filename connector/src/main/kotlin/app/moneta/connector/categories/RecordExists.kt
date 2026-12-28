package app.moneta.connector.categories

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.moneta.connector.tool.ToolContext
import app.moneta.core.database.DatabasePlatform
import kotlinx.coroutines.withContext
import kotlin.uuid.Uuid

/** Есть ли запись категории, удалённая тоже: репозиторий удалённых не отдаёт. */
internal suspend fun ToolContext.categoryExists(id: Uuid): Boolean = withContext(get<DatabasePlatform>().dispatcher) {
    get<SqlDriver>().executeQuery(
        identifier = null,
        sql = "SELECT 1 FROM category WHERE id = ?",
        mapper = { cursor -> QueryResult.Value(cursor.next().value) },
        parameters = 1,
    ) { bindString(0, id.toString()) }.value
}
