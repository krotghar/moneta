package app.moneta.connector.tool

import app.moneta.connector.Harness
import app.moneta.connector.Reply
import app.moneta.connector.expenseTool
import app.moneta.connector.principal
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory
import java.sql.SQLException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class ToolLogTest {
    private val harness = Harness()
    private val alice = principal()
    private val logger = LoggerFactory.getLogger("app.moneta.connector") as Logger
    private val appender = ListAppender<ILoggingEvent>()

    @AfterTest
    fun tearDown() = runBlocking {
        logger.detachAppender(appender)
        harness.replicas.close()
    }

    @Test
    fun `WHEN the handler throws with operation content EXPECT it neither in the answer nor in the log`() = runBlocking {
        // Prepare
        harness.seedAccount(alice)
        appender.start()
        logger.addAppender(appender)
        val expected = listOf<Any>(Reply("Внутренняя ошибка", true), true, emptyList<String>())

        // Do
        val reply = harness.call(
            alice, expenseTool { error("secret-content") },
            "account" to "Кошелёк", "amount" to "10", "request_id" to "request-0001",
        )
        val lines = appender.list.map { it.formattedMessage + it.throwableProxy?.message.orEmpty() }
        val actual = listOf<Any>(
            reply,
            lines.any { "IllegalStateException" in it },
            lines.filter { line -> listOf("secret-content", "Кошелёк", "request-0001").any { it in line } },
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the database fails under a call EXPECT its state in the log without the text`() = runBlocking {
        // Prepare
        harness.seedAccount(alice)
        harness.backend.pullError = IllegalStateException(SQLException("secret-content", "57014"))
        appender.start()
        logger.addAppender(appender)

        // Do
        harness.listAccounts(alice)
        val lines = appender.list.map { it.formattedMessage + it.throwableProxy?.message.orEmpty() }
        val actual = lines.any { "Backend call failed" in it && "57014" in it } to lines.filter { "secret-content" in it }

        // Check
        val expected = true to emptyList<String>()
        assertEquals(expected, actual)
    }
}
