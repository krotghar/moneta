package app.moneta.core.database

import app.moneta.core.database.internal.OperationWrite
import kotlin.test.Test
import kotlin.test.assertEquals

private val statements = mapOf(
    "INSERT INTO operation VALUES (?, ?, ?)" to OperationWrite.Row(0),
    "INSERT INTO operation (id, kind) VALUES (?, ?)" to OperationWrite.Row(0),
    "INSERT INTO operation_tag (operation_id, tag_id) VALUES (?, ?)" to OperationWrite.Row(0),
    "UPDATE operation SET\n    payee_id = ?,\n    updated_at = ?\nWHERE id = ?" to OperationWrite.Row(2),
    "UPDATE operation SET reconciled = 1, updated_at = ?\nWHERE id = ? AND deleted_at IS NULL AND reconciled = 0" to OperationWrite.Row(1),
    "DELETE FROM operation WHERE id = ?" to OperationWrite.Row(0),
    "DELETE FROM operation_tag WHERE operation_id = ?" to OperationWrite.Row(0),
    "INSERT INTO operation (kind, id) VALUES (?, ?)" to OperationWrite.Unknown,
    "INSERT INTO operation VALUES (?, ?), (?, ?)" to OperationWrite.Unknown,
    "INSERT OR REPLACE INTO operation VALUES (?, ?)" to OperationWrite.Unknown,
    "INSERT INTO operation_tag (operation_id, tag_id) SELECT id, ? FROM operation" to OperationWrite.Unknown,
    "UPDATE operation SET id = ? WHERE id = ?" to OperationWrite.Unknown,
    "UPDATE operation SET author_id = ? WHERE author_id = ?" to OperationWrite.Unknown,
    "UPDATE operation SET comment = '?' WHERE id = ?" to OperationWrite.Unknown,
    "UPDATE operation SET comment = ? WHERE id = ? OR payee_id = ?" to OperationWrite.Unknown,
    "UPDATE operation_tag SET tag_id = ? WHERE tag_id = ?" to OperationWrite.Unknown,
    "DELETE FROM operation" to OperationWrite.Unknown,
    "DELETE FROM operation_tag" to OperationWrite.Unknown,
    "DELETE FROM operation_tag WHERE tag_id = ?" to OperationWrite.Unknown,
    "DELETE FROM \"operation\"" to OperationWrite.Unknown,
    "delete from Operation where id = ?" to OperationWrite.Unknown,
    "UPDATE recurring_occurrence SET operation_id = ? WHERE id = ?" to OperationWrite.None,
    "DELETE FROM recurring_operation" to OperationWrite.None,
    "INSERT INTO goal_move (id, operation_id) VALUES (?, ?)" to OperationWrite.None,
)

class OperationWriteTest {

    @Test
    fun `WHEN statement parsed EXPECT its row only for known shapes`() {
        // Do
        val actual = statements.mapValues { (sql, _) -> OperationWrite.of(sql) }

        // Check
        val expected = statements
        assertEquals(expected, actual)
    }
}
