package app.moneta.core.model.common

import kotlin.test.Test
import kotlin.test.assertEquals

class JoinLinkTest {

    @Test
    fun `WHEN link has server and code EXPECT both`() {
        // Prepare
        val expected = JoinLink("https://sync.example.invalid", "ABCD2345")

        // Do
        val actual = parseJoinLink("moneta://join?server=https://sync.example.invalid&code=ABCD2345")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN link is percent encoded with dashed lower case code EXPECT decoded server and clean code`() {
        // Prepare
        val expected = JoinLink("https://sync.example.invalid", "ABCD2345")

        // Do
        val actual = parseJoinLink("moneta://join?server=https%3A%2F%2Fsync.example.invalid%2F&code=abcd-2345")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN link has no server EXPECT null server`() {
        // Prepare
        val expected = JoinLink(null, "ABCD2345")

        // Do
        val actual = parseJoinLink("moneta://join?code=ABCD2345")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN link has empty server value EXPECT null server`() {
        // Prepare
        val expected = JoinLink(null, "ABCD2345")

        // Do
        val actual = parseJoinLink("moneta://join?server=&code=ABCD2345")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN code is too short EXPECT null`() {
        // Prepare
        val expected: JoinLink? = null

        // Do
        val actual = parseJoinLink("moneta://join?code=ABC")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN code is missing EXPECT null`() {
        // Prepare
        val expected: JoinLink? = null

        // Do
        val actual = parseJoinLink("moneta://join?server=https://sync.example.invalid")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN server is not http EXPECT null`() {
        // Prepare
        val expected: JoinLink? = null

        // Do
        val actual = parseJoinLink("moneta://join?server=ftp://sync.example.invalid&code=ABCD2345")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN link is of another scheme or host EXPECT null`() {
        // Prepare
        val expected = listOf<JoinLink?>(null, null)

        // Do
        val actual = listOf(
            parseJoinLink("https://join?code=ABCD2345"),
            parseJoinLink("moneta://other?code=ABCD2345"),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN inbox consumed EXPECT link gone`() {
        // Prepare
        val inbox = JoinLinkInbox()
        inbox.offer(JoinLink(null, "ABCD2345"))
        val expected: JoinLink? = null

        // Do
        inbox.consume()
        val actual = inbox.pending.value

        // Check
        assertEquals(expected, actual)
    }
}
