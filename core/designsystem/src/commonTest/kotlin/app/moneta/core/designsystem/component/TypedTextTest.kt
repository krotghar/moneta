package app.moneta.core.designsystem.component

import kotlin.test.Test
import kotlin.test.assertEquals

class TypedTextTest {
    private val field = TypedText("")

    @Test
    fun `a late answer does not take the letters typed since`() {
        listOf("1", "12", "125").forEach(field::type)

        field.answer("1")

        assertEquals("125", field.shown)
    }

    @Test
    fun `an answer to a text typed twice leaves the later one waiting`() {
        listOf("ab", "a", "ab").forEach(field::type)

        listOf("ab", "a").forEach(field::answer)

        assertEquals("ab", field.shown)
    }

    @Test
    fun `a text of the model itself replaces the field`() {
        field.type("500")
        field.answer("500")

        field.answer("1,25")

        assertEquals("1,25", field.shown)
    }
}
