package app.moneta.core.designsystem.component

import kotlin.test.Test
import kotlin.test.assertEquals

private val latest = listOf("b", "a")
private val held = listOf("a", "b")

class CategoryPickerOrderTest {

    @Test
    fun `WHEN the grid is locked by a touch EXPECT the held order`() {
        // Prepare
        val expected = held

        // Do
        val actual = pickerOrder(latest, held, locked = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the grid is not locked EXPECT the latest order`() {
        // Prepare
        val expected = latest

        // Do
        val actual = pickerOrder(latest, held, locked = false)

        // Check
        assertEquals(expected, actual)
    }
}
