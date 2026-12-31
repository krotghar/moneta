package app.moneta.feature.operations.ios

import kotlin.test.Test
import kotlin.test.assertEquals

class IosFormPartsTest {

    @Test
    fun `WHEN the edge of the keypad falls on a border of the rows EXPECT nothing added`() {
        // Prepare
        val expected = 0f

        // Do
        val actual = edgeSlack(fieldsTop = 500f, rowHeight = 44f, visibleBottom = 588f, rows = 4)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the edge of the keypad falls inside a row EXPECT what is left of it added`() {
        // Prepare
        val expected = 30f

        // Do
        val actual = edgeSlack(fieldsTop = 500f, rowHeight = 44f, visibleBottom = 618f, rows = 4)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the first row is not whole in sight EXPECT nothing added`() {
        // Prepare
        val expected = listOf(0f, 0f)

        // Do
        val actual = listOf(530f, 480f).map { edgeSlack(fieldsTop = 500f, rowHeight = 44f, visibleBottom = it, rows = 4) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN all the rows are in sight EXPECT nothing added`() {
        // Prepare
        val expected = 0f

        // Do
        val actual = edgeSlack(fieldsTop = 500f, rowHeight = 44f, visibleBottom = 700f, rows = 4)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the edge of the keypad falls inside a row of tiles EXPECT it taken over the row if the addition is enough`() {
        // Prepare
        val tiles = listOf(300f..360f, 362f..422f)
        val expected = listOf(40f, 0f, 0f)

        // Do
        val actual = listOf(392f, 400f, 361f).map {
            edgeSlack(fieldsTop = 500f, rowHeight = 44f, visibleBottom = it, rows = 4, tiles = tiles, tilesShare = 0.75f)
        }

        // Check
        assertEquals(expected, actual)
    }
}
