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
    fun `WHEN server is not on a sync subdomain EXPECT no form`() {
        // Prepare
        val expected: String? = null

        // Do
        val actual = issueFormAddress("https://example.invalid")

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

    @Test
    fun `WHEN reading a report sign-in link EXPECT the request id`() {
        // Prepare
        val expected = "abc_DEF-123"

        // Do
        val actual = parseReportLoginLink("moneta://report-login?r=abc_DEF-123")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a sign-in link has an odd request id EXPECT no request`() {
        // Prepare
        val expected: String? = null

        // Do
        val actual = parseReportLoginLink("moneta://report-login?r=abc%2F..")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reading a join link as a sign-in link EXPECT no request`() {
        // Prepare
        val expected: String? = null

        // Do
        val actual = parseReportLoginLink("moneta://join?code=ABCD2345")

        // Check
        assertEquals(expected, actual)
    }
}
