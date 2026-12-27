package app.moneta.core.database.internal

import app.cash.sqldelight.Transacter
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlPreparedStatement
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * Sees every write of the application to `operation` and `operation_tag`, whoever makes it: repositories, sync, a restored
 * backup, raw SQL. A statement of a known shape gives the id of its row, any other one marks everything as changed.
 */
internal class OperationJournalDriver(
    private val delegate: SqlDriver,
    private val journal: OperationJournal,
) : SqlDriver by delegate {
    private val known = MutableStateFlow<Map<String, OperationWrite>>(emptyMap())

    override fun execute(
        identifier: Int?,
        sql: String,
        parameters: Int,
        binders: (SqlPreparedStatement.() -> Unit)?,
    ): QueryResult<Long> {
        val write = known.value[sql] ?: OperationWrite.of(sql).also { parsed ->
            if (identifier != null) known.update { it + (sql to parsed) }
        }
        if (write == OperationWrite.None) return delegate.execute(identifier, sql, parameters, binders)
        if (delegate.currentTransaction() != null) return executeMarked(write, identifier, sql, parameters, binders)
        val writer = Any()
        journal.begin(writer)
        try {
            return executeMarked(write, identifier, sql, parameters, binders)
        } finally {
            journal.end(writer)
        }
    }

    private fun executeMarked(
        write: OperationWrite,
        identifier: Int?,
        sql: String,
        parameters: Int,
        binders: (SqlPreparedStatement.() -> Unit)?,
    ): QueryResult<Long> {
        if (write !is OperationWrite.Row || binders == null) {
            journal.mark(null)
            return delegate.execute(identifier, sql, parameters, binders)
        }
        return delegate.execute(identifier, sql, parameters) {
            val statement = IdReader(this, write.idParameter)
            statement.binders()
            journal.mark(statement.id)
        }
    }

    override fun newTransaction(): QueryResult<Transacter.Transaction> {
        val outermost = delegate.currentTransaction() == null
        val result = delegate.newTransaction()
        if (outermost) {
            val transaction = result.value
            journal.begin(transaction)
            transaction.afterCommit { journal.end(transaction) }
            transaction.afterRollback { journal.end(transaction) }
        }
        return result
    }

    private class IdReader(private val delegate: SqlPreparedStatement, private val idParameter: Int) : SqlPreparedStatement by delegate {
        var id: String? = null
            private set

        override fun bindString(index: Int, string: String?) {
            if (index == idParameter) id = string
            delegate.bindString(index, string)
        }
    }
}

/** What a statement does to `operation` and `operation_tag`. */
internal sealed interface OperationWrite {
    data object None : OperationWrite

    /** Writes the one operation whose id is bound to [idParameter] (from 0). */
    data class Row(val idParameter: Int) : OperationWrite

    data object Unknown : OperationWrite

    companion object {
        private val SPACES = Regex("\\s+")
        private val MENTION = Regex("\\boperation(_tag)?\\b", RegexOption.IGNORE_CASE)
        private val UNSAFE = Regex("['\"`;]|--|/\\*|\\?\\d|\\b(OR|SELECT)\\b", RegexOption.IGNORE_CASE)
        private val INSERT = Regex("INSERT INTO (operation( ?\\(id\\b[^()]*\\))?|operation_tag( ?\\(operation_id\\b[^()]*\\))?) VALUES ?\\(\\?[^()]*\\)")
        private val BY_ID = Regex("(UPDATE operation SET (?!.*\\bid =.*WHERE).*|DELETE FROM operation )WHERE id = \\?( AND .*)?")
        private val TAG_BY_ID = Regex("DELETE FROM operation_tag WHERE operation_id = \\?( AND .*)?")

        fun of(sql: String): OperationWrite {
            if (!MENTION.containsMatchIn(sql)) return None
            val text = sql.trim().replace(SPACES, " ")
            return when {
                UNSAFE.containsMatchIn(text) -> Unknown
                INSERT.matches(text) || TAG_BY_ID.matches(text) -> Row(0)
                BY_ID.matches(text) -> Row(text.substringBefore(" WHERE id = ?").count { it == '?' })
                else -> Unknown
            }
        }
    }
}
