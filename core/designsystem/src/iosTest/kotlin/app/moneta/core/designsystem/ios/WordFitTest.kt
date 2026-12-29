package app.moneta.core.designsystem.ios

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WordFitTest {

    @Test
    fun `a line that ends inside a word tears it`() {
        assertTrue(tornAt("Общественный транспорт", end = 11))
    }

    @Test
    fun `a line that ends after a space or a hyphen keeps the words`() {
        assertFalse(tornAt("Общественный транспорт", end = 13))
        assertFalse(tornAt("Санкт-Петербург", end = 6))
        assertFalse(tornAt("Кафе/ресторан", end = 5))
    }

    @Test
    fun `a number tied to its word stays with it`() {
        assertTrue(tornAt("Запланировано:\u00A08", end = 13))
        assertTrue(tornAt("Запланировано:\u00A08", end = 15))
    }

    @Test
    fun `the end of the text is not a tear`() {
        assertFalse(tornAt("Кафе", end = 4))
    }
}
