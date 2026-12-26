package app.moneta.feature.operations.table.line

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

private val january = LocalDate(2027, 1, 3)
private val december = LocalDate(2026, 12, 26)

class LineDateTest {

    @Test
    fun `WHEN December is typed in early January EXPECT the December just gone`() {
        // Prepare
        val expected = LocalDate(2026, 12, 28)

        // Do
        val actual = LineDate.parse("28.12", january)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN January is typed late in December EXPECT the January to come`() {
        // Prepare
        val expected = LocalDate(2027, 1, 5)

        // Do
        val actual = LineDate.parse("05.01", december)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN written with any separator and year EXPECT the same day`() {
        // Prepare
        val expected = List(7) { LocalDate(2026, 12, 24) } + LocalDate(2024, 12, 24)

        // Do
        val actual = listOf("24.12", "24/12", "24,12", "24 12", " 24.12 ", "24.12.26", "24.12.2026", "24.12.24")
            .map { LineDate.parse(it, december) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there is no such day EXPECT nothing`() {
        // Prepare
        val expected = List<LocalDate?>(8) { null }

        // Do
        val actual = listOf("31.02", "29.02", "0.12", "24.13", "24", "24.12.1", "24.12.202", "").map { LineDate.parse(it, december) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the twenty ninth of February is near EXPECT that day`() {
        // Prepare
        val expected = LocalDate(2028, 2, 29)

        // Do
        val actual = LineDate.parse("29.02", LocalDate(2027, 12, 1))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN shown EXPECT the year wherever the day and month alone would read otherwise`() {
        // Prepare
        val expected = listOf("24.12", "28.12.25", "05.01.27", "28.12.26")

        // Do
        val actual = listOf(
            LocalDate(2026, 12, 24) to december,
            LocalDate(2025, 12, 28) to december,
            LocalDate(2027, 1, 5) to december,
            // Of this year, but typed short it would be the December before.
            LocalDate(2026, 12, 28) to LocalDate(2026, 1, 3),
        ).map { (date, today) -> LineDate.text(date, today) }

        // Check
        assertEquals(expected, actual)
    }
}
