package app.moneta.feature.operations.entry.logic

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlinx.datetime.LocalDate

class RecordedTextTest {

    @Test
    fun `WHEN author is known EXPECT name and Yerevan time`() {
        // Prepare
        val expected = "Добавил(а): Аня · 26 декабря, 14:05"

        // Do
        val actual = recordedText(Instant.parse("2026-12-26T10:05:59Z"), "Аня", LocalDate(2026, 12, 27))

        // Check
        assertEquals(expected, actual)
    }
}
