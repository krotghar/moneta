package app.moneta.server.db

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.flywaydb.core.Flyway
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Types
import javax.sql.DataSource

/** Значение, которое надо привязать к колонке jsonb. */
@JvmInline
value class JsonText(val text: String)

class Db(val dataSource: DataSource) {
    fun <T> tx(block: (Connection) -> T): T = dataSource.connection.use { c ->
        c.autoCommit = false
        try {
            val result = block(c)
            c.commit()
            result
        } catch (e: Throwable) {
            c.rollback()
            throw e
        }
    }

    suspend fun <T> inTx(block: (Connection) -> T): T = withContext(Dispatchers.IO) { tx(block) }

    companion object {
        fun migrate(dataSource: DataSource) {
            Flyway.configure().dataSource(dataSource).load().migrate()
        }
    }
}

private fun PreparedStatement.bind(params: Array<out Any?>) {
    params.forEachIndexed { i, p ->
        val index = i + 1
        when (p) {
            null -> setNull(index, Types.NULL)
            is JsonText -> setObject(index, p.text, Types.OTHER)
            else -> setObject(index, p)
        }
    }
}

fun <T> Connection.query(sql: String, vararg params: Any?, map: (ResultSet) -> T): List<T> =
    prepareStatement(sql).use { st ->
        st.bind(params)
        st.executeQuery().use { rs ->
            val out = mutableListOf<T>()
            while (rs.next()) out += map(rs)
            out
        }
    }

fun Connection.update(sql: String, vararg params: Any?): Int =
    prepareStatement(sql).use { st ->
        st.bind(params)
        st.executeUpdate()
    }
