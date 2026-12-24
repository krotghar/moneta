package app.moneta.server

import app.moneta.server.auth.CodeLogins
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

private val phone: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")

class CodeLoginsTest {

    @Test
    fun `WHEN an owner exceeds its limit EXPECT only its oldest login gone`() {
        // Prepare
        val logins = CodeLogins<String>(TestClock(), maxPendingPerOwner = 2)
        val stranger = logins.start("stranger", "b")!!
        val own = listOf("1", "2").map { logins.start(it, "a")!! }

        // Do
        val fresh = logins.start("3", "a")!!
        val actual = (listOf(stranger) + own + fresh).map { logins.inspect(it.code)?.payload }

        // Check
        val expected = listOf("stranger", null, "2", "3")
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the oldest login is approved EXPECT the next one gives way`() {
        // Prepare
        val logins = CodeLogins<String>(TestClock(), maxPendingPerOwner = 2)
        val own = listOf("1", "2").map { logins.start(it, "a")!! }
        logins.approve(own[0].code, phone)

        // Do
        logins.start("3", "a")
        val actual = own.map { logins.poll(it.id) }

        // Check
        val expected = listOf(CodeLogins.Poll.Approved(phone, "1"), CodeLogins.Poll.Unknown)
        assertEquals<Any>(expected, actual)
    }

    @Test
    fun `WHEN all logins of the owner are approved EXPECT a new one is refused`() {
        // Prepare
        val logins = CodeLogins<String>(TestClock(), maxPendingPerOwner = 1)
        logins.approve(logins.start("1", "a")!!.code, phone)

        // Do
        val actual = logins.start("2", "a")

        // Check
        val expected: CodeLogins.Start? = null
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN logins have no owner EXPECT only the common limit`() {
        // Prepare
        val logins = CodeLogins<String>(TestClock(), maxPending = 3, maxPendingPerOwner = 1)

        // Do
        val actual = List(4) { logins.start("$it") != null }

        // Check
        val expected = listOf(true, true, true, false)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN all places are taken EXPECT the largest owner gives way with its oldest login`() {
        // Prepare
        val logins = CodeLogins<String>(TestClock(), maxPending = 4)
        val pending = listOf("a1" to "a", "b1" to "b", "b2" to "b", "c1" to "c").map { (name, owner) -> logins.start(name, owner)!! }

        // Do
        val fresh = logins.start("d1", "d")!!
        val actual = (pending + fresh).map { logins.inspect(it.code)?.payload }

        // Check
        val expected = listOf("a1", null, "b2", "c1", "d1")
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN all places are taken EXPECT an approved login not yet collected stays`() {
        // Prepare
        val logins = CodeLogins<String>(TestClock(), maxPending = 4)
        val pending = listOf("a1" to "a", "b1" to "b", "b2" to "b", "b3" to "b").map { (name, owner) -> logins.start(name, owner)!! }
        logins.approve(pending[1].code, phone)
        logins.approve(pending[2].code, phone)

        // Do
        logins.start("c1", "c")
        val actual = pending.map { logins.poll(it.id) }

        // Check
        val expected = listOf(
            CodeLogins.Poll.Unknown, CodeLogins.Poll.Approved(phone, "b1"), CodeLogins.Poll.Approved(phone, "b2"),
            CodeLogins.Poll.Waiting,
        )
        assertEquals<Any>(expected, actual)
    }

    @Test
    fun `WHEN all places are approved EXPECT a new login is refused`() {
        // Prepare
        val logins = CodeLogins<String>(TestClock(), maxPending = 2)
        listOf("a", "b").forEach { logins.approve(logins.start(it, it)!!.code, phone) }

        // Do
        val actual = logins.start("c", "c")

        // Check
        val expected: CodeLogins.Start? = null
        assertEquals(expected, actual)
    }
}
