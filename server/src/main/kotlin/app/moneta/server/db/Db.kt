package app.moneta.server.db

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.flywaydb.core.Flyway
import org.postgresql.ds.PGSimpleDataSource
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.SQLException
import java.sql.SQLTransientConnectionException
import java.sql.Types
import javax.sql.DataSource
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Значение, которое надо привязать к колонке jsonb. */
@JvmInline
value class JsonText(val text: String)

/**
 * Сколько сервер ждёт Postgres. Самые долгие законные операции (пачка первой заливки, страница pull, отчёт со
 * скриншотами) занимают доли секунды, а клиент ждёт ответа 120 с.
 */
class DbLimits(
    val connection: Duration = 10.seconds,
    val lock: Duration = 10.seconds,
    val statement: Duration = 30.seconds,
    /** Молчание сокета: база зависла или пропала. Больше [statement], иначе сработает раньше него. */
    val socket: Duration = 45.seconds,
    val poolSize: Int = 10,
)

private const val CONNECTION_CLASS = "08"

/** query_canceled, lock_not_available, deadlock_detected; остановка, падение и запуск базы. */
private val RETRYABLE_STATES = setOf("57014", "55P03", "40P01", "57P01", "57P02", "57P03")

/** База не ответила за [DbLimits] или недоступна: запрос можно повторить. */
fun Throwable.isDbUnavailable(): Boolean = generateSequence(this) { it.cause }.take(10).any { e ->
    e is SQLTransientConnectionException ||
        e is SQLException && e.sqlState.orEmpty().let { it in RETRYABLE_STATES || it.startsWith(CONNECTION_CLASS) }
}

class Db(val dataSource: DataSource) {
    fun <T> tx(block: (Connection) -> T): T = dataSource.connection.use { c ->
        c.autoCommit = false
        try {
            val result = block(c)
            c.commit()
            result
        } catch (e: Throwable) {
            try {
                c.rollback()
            } catch (rollback: SQLException) {
                e.addSuppressed(rollback)
            }
            throw e
        }
    }

    suspend fun <T> inTx(block: (Connection) -> T): T = withContext(Dispatchers.IO) { tx(block) }

    companion object {
        /** Миграции идут своим соединением без [limits]: перестройка большой таблицы вправе быть долгой. */
        fun open(url: String, user: String, password: String, limits: DbLimits = DbLimits()): Db {
            migrate(PGSimpleDataSource().apply { setUrl(url); setUser(user); setPassword(password) })
            return Db(
                HikariDataSource(
                    HikariConfig().apply {
                        jdbcUrl = url
                        username = user
                        this.password = password
                        maximumPoolSize = limits.poolSize
                        connectionTimeout = limits.connection.inWholeMilliseconds
                        addDataSourceProperty("socketTimeout", limits.socket.inWholeSeconds.toString())
                        // Не свойством `options`: его молча перебил бы такой же параметр в адресе базы.
                        connectionInitSql = "set statement_timeout = ${limits.statement.inWholeMilliseconds}; " +
                            "set lock_timeout = ${limits.lock.inWholeMilliseconds}"
                    },
                ),
            )
        }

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
