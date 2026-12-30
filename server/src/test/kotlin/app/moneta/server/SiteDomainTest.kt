package app.moneta.server

import kotlin.test.Test
import kotlin.test.assertEquals

class SiteDomainTest {

    @Test
    fun `WHEN the domain is public EXPECT its https address, for anything else null`() {
        // Prepare
        val expected = mapOf(
            "example.invalid" to "https://example.invalid",
            " Budget.Example.invalid " to "https://budget.example.invalid",
            "" to null,
            "localhost" to null,
            "site.localhost" to null,
            "http://localhost" to null,
            "a.invalid, b.invalid" to null,
        )

        // Do
        val actual = expected.mapValues { (text, _) -> parseSiteDomain(text) }

        // Check
        assertEquals(expected, actual)
    }
}
