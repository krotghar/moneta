package app.moneta.core.database

import app.cash.sqldelight.Query
import app.cash.sqldelight.Transacter
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlCursor
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlPreparedStatement
import kotlin.js.JsAny
import kotlin.js.Promise
import kotlinx.coroutines.await

/**
 * A synchronous SQLDelight driver over sql.js (SQLite compiled to wasm) on the page's main thread. The database
 * lives only in memory. Synchronous on purpose: the repositories call `executeAsList`/`transaction`, which the
 * asynchronous web-worker driver does not allow.
 */
class SqlJsDriver(private val db: JsAny) : SqlDriver {
    private val listeners = mutableMapOf<String, MutableSet<Query.Listener>>()
    private var transaction: Transaction? = null

    override fun <R> executeQuery(
        identifier: Int?,
        sql: String,
        mapper: (SqlCursor) -> QueryResult<R>,
        parameters: Int,
        binders: (SqlPreparedStatement.() -> Unit)?,
    ): QueryResult<R> {
        val statement = prepare(db, sql)
        try {
            if (binders != null) bind(statement, Binder(parameters).apply(binders).values)
            return mapper(Cursor(statement))
        } finally {
            free(statement)
        }
    }

    override fun execute(
        identifier: Int?,
        sql: String,
        parameters: Int,
        binders: (SqlPreparedStatement.() -> Unit)?,
    ): QueryResult<Long> {
        val statement = prepare(db, sql)
        try {
            if (binders != null) bind(statement, Binder(parameters).apply(binders).values)
            step(statement)
        } finally {
            free(statement)
        }
        return QueryResult.Value(rowsModified(db).toLong())
    }

    override fun newTransaction(): QueryResult<Transacter.Transaction> {
        val enclosing = transaction
        val created = Transaction(enclosing)
        transaction = created
        if (enclosing == null) exec(db, "BEGIN TRANSACTION")
        return QueryResult.Value(created)
    }

    override fun currentTransaction(): Transacter.Transaction? = transaction

    override fun addListener(vararg queryKeys: String, listener: Query.Listener) {
        queryKeys.forEach { listeners.getOrPut(it) { linkedSetOf() }.add(listener) }
    }

    override fun removeListener(vararg queryKeys: String, listener: Query.Listener) {
        queryKeys.forEach { listeners[it]?.remove(listener) }
    }

    override fun notifyListeners(vararg queryKeys: String) {
        queryKeys.flatMapTo(linkedSetOf()) { listeners[it].orEmpty() }.forEach { it.queryResultsChanged() }
    }

    override fun close() = closeDb(db)

    private inner class Transaction(override val enclosingTransaction: Transaction?) : Transacter.Transaction() {
        override fun endTransaction(successful: Boolean): QueryResult<Unit> {
            if (enclosingTransaction == null) exec(db, if (successful) "COMMIT" else "ROLLBACK")
            transaction = enclosingTransaction
            return QueryResult.Unit
        }
    }

    private class Binder(parameters: Int) : SqlPreparedStatement {
        val values: JsAny = newArray(parameters)

        override fun bindBytes(index: Int, bytes: ByteArray?) = error("SqlJsDriver does not support BLOB columns")
        override fun bindLong(index: Int, long: Long?) = if (long == null) setNull(values, index) else setLong(values, index, long)
        override fun bindDouble(index: Int, double: Double?) =
            if (double == null) setNull(values, index) else setDouble(values, index, double)
        override fun bindString(index: Int, string: String?) =
            if (string == null) setNull(values, index) else setString(values, index, string)
        override fun bindBoolean(index: Int, boolean: Boolean?) = bindLong(index, boolean?.let { if (it) 1L else 0L })
    }

    private class Cursor(private val statement: JsAny) : SqlCursor {
        private var row: JsAny? = null

        override fun next(): QueryResult<Boolean> {
            val has = step(statement)
            row = if (has) currentRow(statement) else null
            return QueryResult.Value(has)
        }

        private fun row(): JsAny = row ?: error("No current row")

        override fun getString(index: Int): String? = if (isNull(row(), index)) null else cellString(row(), index)
        override fun getLong(index: Int): Long? = if (isNull(row(), index)) null else cellLong(row(), index)
        override fun getDouble(index: Int): Double? = if (isNull(row(), index)) null else cellDouble(row(), index)
        override fun getBoolean(index: Int): Boolean? = getLong(index)?.let { it != 0L }
        override fun getBytes(index: Int): ByteArray? = error("SqlJsDriver does not support BLOB columns")
    }

    companion object {
        /** Loads sql.js (the page includes `sql-wasm.js`, the `.wasm` lies next to it) and opens an empty database. */
        suspend fun open(): SqlJsDriver = create(loadSqlJs().awaitAny())

        /** An empty database with the schema on the loaded sql.js module [sqlJs]. */
        internal fun create(sqlJs: JsAny): SqlJsDriver {
            val driver = SqlJsDriver(newDatabase(sqlJs))
            driver.execute(null, "PRAGMA foreign_keys = ON", 0)
            MonetaDatabase.Schema.create(driver)
            driver.execute(null, "PRAGMA user_version = ${MonetaDatabase.Schema.version}", 0)
            return driver
        }
    }
}

private suspend fun Promise<JsAny?>.awaitAny(): JsAny = await()!!

private fun loadSqlJs(): Promise<JsAny?> = js("initSqlJs({ locateFile: function (f) { return f; } })")
private fun newDatabase(sql: JsAny): JsAny = js("new sql.Database()")
private fun exec(db: JsAny, sql: String): Unit = js("{ db.exec(sql); }")
private fun closeDb(db: JsAny): Unit = js("{ db.close(); }")
private fun prepare(db: JsAny, sql: String): JsAny = js("db.prepare(sql)")
private fun bind(statement: JsAny, values: JsAny): Unit = js("{ statement.bind(values); }")
private fun step(statement: JsAny): Boolean = js("statement.step()")
private fun free(statement: JsAny): Unit = js("{ statement.free(); }")
private fun rowsModified(db: JsAny): Int = js("db.getRowsModified()")
private fun currentRow(statement: JsAny): JsAny = js("statement.get(null, { useBigInt: true })")
private fun newArray(size: Int): JsAny = js("new Array(size).fill(null)")
private fun setNull(array: JsAny, index: Int): Unit = js("{ array[index] = null; }")
// sql.js binds a BigInt as TEXT (then `'0' = 0` is false in SQLite): a Long goes as a number while it is exact.
private fun setLong(array: JsAny, index: Int, value: Long): Unit =
    js("{ if (value < -9007199254740991n || value > 9007199254740991n) throw new Error('Long out of the exact range: ' + value); array[index] = Number(value); }")
private fun setDouble(array: JsAny, index: Int, value: Double): Unit = js("{ array[index] = value; }")
private fun setString(array: JsAny, index: Int, value: String): Unit = js("{ array[index] = value; }")
private fun isNull(row: JsAny, index: Int): Boolean = js("row[index] === null || row[index] === undefined")
private fun cellString(row: JsAny, index: Int): String = js("String(row[index])")
// A REAL cell (an expression) is truncated, as SQLite and JDBC do; BigInt alone throws on a fraction.
private fun cellLong(row: JsAny, index: Int): Long =
    js("typeof row[index] === 'number' ? BigInt(Math.trunc(row[index])) : BigInt.asIntN(64, BigInt(row[index]))")
private fun cellDouble(row: JsAny, index: Int): Double = js("Number(row[index])")
