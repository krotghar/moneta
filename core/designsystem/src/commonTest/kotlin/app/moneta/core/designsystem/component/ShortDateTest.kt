package app.moneta.core.designsystem.component

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.LocalDate

private val TODAY = LocalDate(2026, 12, 26)

class ShortDateTest {

    @Test
    fun `WHEN December is typed in January EXPECT the year just passed`() {
        // Prepare
        val expected = LocalDate(2026, 12, 28)

        // Do
        val actual = parseShortDate("28.12", LocalDate(2027, 1, 2))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN January is typed in December EXPECT the coming year`() {
        // Prepare
        val expected = LocalDate(2027, 1, 2)

        // Do
        val actual = parseShortDate("02.01", LocalDate(2026, 12, 28))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN past dates are not allowed EXPECT the nearest coming one`() {
        // Prepare
        val expected = LocalDate(2027, 12, 24)

        // Do
        val actual = parseShortDate("24.12", TODAY) { it >= TODAY }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two dates are equally near EXPECT the later one`() {
        // Prepare
        val expected = LocalDate(2028, 7, 1)

        // Do
        // 183 days from 31 December 2027 either way.
        val actual = parseShortDate("01.07", LocalDate(2027, 12, 31))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN 29 February has no year EXPECT the nearest leap year`() {
        // Prepare
        val expected = LocalDate(2028, 2, 29)

        // Do
        val actual = parseShortDate("29.02", TODAY)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the year has two digits or four EXPECT it taken as it is`() {
        // Prepare
        val expected = listOf(LocalDate(2027, 12, 24), LocalDate(2019, 3, 5))

        // Do
        val actual = listOf(parseShortDate("24.12.27", TODAY), parseShortDate(" 5.3.2019 ", TODAY))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the text is not a date EXPECT nothing`() {
        // Prepare
        val typed = listOf("", "24", "24.", "31.02", "29.02.2027", "24.13", "24.12.", "24.12.202", "24.12.0027", "24.12x", "24,12", "мусор")
        val expected = typed.map { null }

        // Do
        val actual = typed.map { parseShortDate(it, TODAY) }

        // Check
        assertEquals<List<LocalDate?>>(expected, actual)
    }

    @Test
    fun `WHEN a saved date is formatted EXPECT it read back`() {
        // Prepare
        val expected = LocalDate(2030, 1, 5)

        // Do
        val actual = parseShortDate(formatShortDate(expected), TODAY)

        // Check
        assertEquals(expected, actual)
    }
}
