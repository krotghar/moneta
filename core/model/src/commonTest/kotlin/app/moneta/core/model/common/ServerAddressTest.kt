package app.moneta.core.model.common

import kotlin.test.Test
import kotlin.test.assertEquals

class ServerAddressTest {

    @Test
    fun `WHEN saved and built-in addresses exist EXPECT saved`() {
        // Prepare
        val expected = "https://saved.example.invalid"

        // Do
        val actual = resolveServerAddress("https://saved.example.invalid", "https://built-in.example.invalid")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no saved address EXPECT built-in`() {
        // Prepare
        val expected = "https://built-in.example.invalid"

        // Do
        val actual = resolveServerAddress(null, "https://built-in.example.invalid")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN saved address is blank EXPECT built-in`() {
        // Prepare
        val expected = "https://built-in.example.invalid"

        // Do
        val actual = resolveServerAddress("   ", "https://built-in.example.invalid")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN both addresses absent EXPECT null`() {
        // Prepare
        val expected: String? = null

        // Do
        val actual = resolveServerAddress(null, "")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN address has spaces and trailing slashes EXPECT trimmed`() {
        // Prepare
        val expected = "https://saved.example.invalid"

        // Do
        val actual = resolveServerAddress("  https://saved.example.invalid//  ", null)

        // Check
        assertEquals(expected, actual)
    }
}
