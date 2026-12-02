package app.moneta.feature.backup.internal

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlCursor
import app.cash.sqldelight.db.SqlDriver

internal object DatabaseContentCopier {
    // Sync metadata belongs to this device and its family: a restored backup must not carry it.
    val EXCLUDED_TABLES = setOf("local_state", "backup_manifest", "android_metadata", "sync_shadow", "sync_outbox", "sync_inbox")

    private enum class Kind { LONG, STRING, DOUBLE, BYTES }

    private class Column(val name: String, val kind: Kind)

    fun tables(driver: SqlDriver): Set<String> =
        queryStrings(driver, "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%'")
            .toSet() - EXCLUDED_TABLES

    /** Column names of every copied table; used to compare the layout of two databases. */
    fun columnLayout(driver: SqlDriver): Map<String, Set<String>> =
        tables(driver).associateWith { table -> columns(driver, table).map { it.name }.toSet() }

    /**
     * Replaces all rows of [target] with the rows of [source] in one transaction of [target];
     * [source] is read in one transaction too, so the copy is a consistent snapshot.
     * Returns the copied tables.
     */
    fun replaceContents(source: SqlDriver, target: SqlDriver): Set<String> {
        val sourceTables = tables(source)
        check(sourceTables == tables(target)) { "table set mismatch" }
        val ordered = sourceTables.sorted()
        RawTransacter(target).transaction {
            target.execute(null, "PRAGMA defer_foreign_keys = ON", 0)
            RawTransacter(source).transaction {
                for (table in ordered) copyTable(source, target, table)
            }
        }
        return sourceTables
    }

    private fun copyTable(source: SqlDriver, target: SqlDriver, table: String) {
        val columns = columns(target, table)
        val names = columns.joinToString(", ") { quote(it.name) }
        val placeholders = columns.joinToString(", ") { "?" }
        val insert = "INSERT INTO ${quote(table)} ($names) VALUES ($placeholders)"
        target.execute(null, "DELETE FROM ${quote(table)}", 0)
        source.executeQuery(
            null,
            "SELECT $names FROM ${quote(table)}",
            { cursor: SqlCursor ->
                while (cursor.next().value) {
                    target.execute(null, insert, columns.size) {
                        columns.forEachIndexed { i, column ->
                            when (column.kind) {
                                Kind.LONG -> bindLong(i, cursor.getLong(i))
                                Kind.STRING -> bindString(i, cursor.getString(i))
                                Kind.DOUBLE -> bindDouble(i, cursor.getDouble(i))
                                Kind.BYTES -> bindBytes(i, cursor.getBytes(i))
                            }
                        }
                    }
                }
                QueryResult.Unit
            },
            0,
        )
    }

    private fun columns(driver: SqlDriver, table: String): List<Column> {
        val result = mutableListOf<Column>()
        driver.executeQuery(
            null,
            "PRAGMA table_info(${quote(table)})",
            { cursor: SqlCursor ->
                while (cursor.next().value) {
                    result += Column(cursor.getString(1)!!, kindOf(cursor.getString(2).orEmpty()))
                }
                QueryResult.Unit
            },
            0,
        )
        return result
    }

    private fun quote(name: String): String = "\"${name.replace("\"", "\"\"")}\""

    private fun kindOf(declaredType: String): Kind {
        val type = declaredType.uppercase()
        return when {
            "INT" in type -> Kind.LONG
            "CHAR" in type || "CLOB" in type || "TEXT" in type -> Kind.STRING
            "REAL" in type || "FLOA" in type || "DOUB" in type -> Kind.DOUBLE
            else -> Kind.BYTES
        }
    }
}

internal fun queryStrings(driver: SqlDriver, sql: String): List<String> {
    val result = mutableListOf<String>()
    driver.executeQuery(
        null,
        sql,
        { cursor: SqlCursor ->
            while (cursor.next().value) result += cursor.getString(0).orEmpty()
            QueryResult.Unit
        },
        0,
    )
    return result
}
