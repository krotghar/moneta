package app.moneytracker.imports.zenmoney.mapper

import kotlin.test.Test
import kotlin.test.assertEquals

class ZenIconsTest {

    @Test
    fun `WHEN icon id is known EXPECT symbol name`() {
        // Prepare
        val expected = "coffee"

        // Do
        val actual = zenIconToSymbol("1016_coffee_cup")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN icon id is unknown EXPECT null`() {
        // Prepare
        val expected: String? = null

        // Do
        val actual = zenIconToSymbol("0000_unknown")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN icon id is null EXPECT null`() {
        // Prepare
        val expected: String? = null

        // Do
        val actual = zenIconToSymbol(null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN icon id is blank EXPECT null`() {
        // Prepare
        val expected: String? = null

        // Do
        val actual = zenIconToSymbol("  ")

        // Check
        assertEquals(expected, actual)
    }
}
