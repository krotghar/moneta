package app.moneta.core.model.common

import kotlin.test.Test
import kotlin.test.assertEquals

class ProblemReportsTest {

    @Test
    fun `WHEN server is on the sync subdomain EXPECT the issue subdomain over https`() {
        // Prepare
        val expected = "https://issue.example.invalid/"

        // Do
        val actual = issueFormAddress("https://sync.example.invalid/")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN server has a port EXPECT the issue address without it`() {
        // Prepare
        val expected = "https://issue.example.invalid/"

        // Do
        val actual = issueFormAddress("http://SYNC.example.invalid:8443")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN server is local EXPECT the local issue site`() {
        // Prepare
        val expected = "http://issue.localhost/"

        // Do
        val actual = issueFormAddress("http://127.0.0.1:8080")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the page is on the local landing EXPECT the local issue site`() {
        // Prepare
        val expected = "http://issue.localhost/"

        // Do
        val actual = issueFormAddress("https://site.localhost")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN server is not on a sync subdomain EXPECT no form`() {
        // Prepare
        val expected: String? = null

        // Do
        val actual = issueFormAddress("https://example.invalid")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the site is the landing EXPECT the issue subdomain of its host`() {
        // Prepare
        val expected = "https://issue.example.invalid/"

        // Do
        val actual = landingFormAddress("https://Example.invalid/app/")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the landing address has no scheme EXPECT no form`() {
        // Prepare
        val expected: String? = null

        // Do
        val actual = landingFormAddress("example.invalid")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN building the form url with token and version EXPECT both in the fragment encoded`() {
        // Prepare
        val expected = "https://issue.example.invalid/#t=rl_ab-c_d&v=0.2.1%20%CE%B2"

        // Do
        val actual = issueFormUrl("https://issue.example.invalid/", "rl_ab-c_d", "0.2.1 β")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN building the form url without token and version EXPECT the bare address`() {
        // Prepare
        val expected = "https://issue.example.invalid/"

        // Do
        val actual = issueFormUrl("https://issue.example.invalid/", null, " ")

        // Check
        assertEquals(expected, actual)
    }
}
