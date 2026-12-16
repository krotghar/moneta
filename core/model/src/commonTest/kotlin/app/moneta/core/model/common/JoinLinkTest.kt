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

    @Test
    fun `WHEN an https join link is opened EXPECT the code with the sync server of that site`() {
        // Prepare
        val expected = JoinLink("https://sync.example.invalid", "K7QM2XPA")

        // Do
        val actual = parseJoinLink("https://example.invalid/join?c=k7qm-2xpa")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an https join link carries a server EXPECT it ignored`() {
        // Prepare
        val expected = JoinLink("https://sync.example.invalid", "K7QM2XPA")

        // Do
        val actual = parseJoinLink("https://example.invalid/join?c=K7QM2XPA&server=https://evil.example.invalid")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an https join link has a port and capitals in the host EXPECT the sync server without the port in lower case`() {
        // Prepare
        val expected = JoinLink("https://sync.example.invalid", "K7QM2XPA")

        // Do
        val actual = parseJoinLink("https://Example.Invalid:8443/join?c=K7QM2XPA")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a moneta join link has no server EXPECT the code without a server`() {
        // Prepare
        val expected = JoinLink(null, "K7QM2XPA")

        // Do
        val actual = parseJoinLink("moneta://join?code=K7QM2XPA")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a site is on https EXPECT the sync subdomain`() {
        // Prepare
        val expected = "https://sync.example.invalid"

        // Do
        val actual = syncAddressOfSite("https://example.invalid/")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an https link has another path EXPECT no join link`() {
        // Prepare
        val expected: JoinLink? = null

        // Do
        val actual = parseJoinLink("https://example.invalid/joinus?c=K7QM2XPA")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the server is on the sync subdomain EXPECT the site at the domain root`() {
        // Prepare
        val expected = "https://example.invalid"

        // Do
        val actual = siteAddress("https://sync.example.invalid/")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the server is plain http EXPECT no site`() {
        // Prepare
        val expected: String? = null

        // Do
        val actual = siteAddress("http://sync.example.invalid")

        // Check
        assertEquals(expected, actual)
    }
}
