package app.moneta.connector.categories

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.moneta.connector.tool.ToolContext
import app.moneta.core.database.DatabasePlatform
import kotlinx.coroutines.withContext
import kotlin.uuid.Uuid

internal class CategoryRecord(val deleted: Boolean)

/** Запись категории вместе с удалёнными: репозиторий удалённых не отдаёт. */
internal suspend fun ToolContext.categoryRecord(id: Uuid): CategoryRecord? = withContext(get<DatabasePlatform>().dispatcher) {
    get<SqlDriver>().executeQuery(
        identifier = null,
        sql = "SELECT deleted_at FROM category WHERE id = ?",
        mapper = { cursor ->
            QueryResult.Value(if (cursor.next().value) CategoryRecord(deleted = cursor.getLong(0) != null) else null)
        },
        parameters = 1,
    ) { bindString(0, id.toString()) }.value
}
