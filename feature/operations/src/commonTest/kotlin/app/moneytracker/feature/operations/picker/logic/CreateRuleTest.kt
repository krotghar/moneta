package app.moneytracker.feature.operations.picker.logic

import kotlin.test.Test
import kotlin.test.assertEquals

class CreateRuleTest {

    @Test
    fun `WHEN query is a new name EXPECT create offered`() {
        // Prepare
        val expected = true

        // Do
        val actual = CreateRule.canCreate("Cafe", listOf("Pizza"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN query equals an existing name in other case EXPECT create not offered`() {
        // Prepare
        val expected = false

        // Do
        val actual = CreateRule.canCreate(" pizza ", listOf("Pizza"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN query is blank EXPECT create not offered`() {
        // Prepare
        val expected = false

        // Do
        val actual = CreateRule.canCreate("   ", emptyList())

        // Check
        assertEquals(expected, actual)
    }
}
