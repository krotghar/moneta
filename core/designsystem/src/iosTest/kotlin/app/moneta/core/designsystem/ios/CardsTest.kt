package app.moneta.core.designsystem.ios

import kotlin.test.Test
import kotlin.test.assertEquals

class CardsTest {

    private fun part(own: Boolean, vararg names: String) = CardPart(own, names.map { name -> { place: RowPlace -> name to place } })

    private fun cards(vararg parts: CardPart<Pair<String, RowPlace>>) = parts.toList().inCards()

    @Test
    fun `WHEN single ones stand side by side EXPECT them in one card and groups in their own`() {
        // Prepare
        val expected = listOf(listOf("Кот", "Подарки"), listOf("Еда", "Кафе"), listOf("Дом", "Аренда"), listOf("Отпуск"))

        // Do
        val cards = cards(part(false, "Кот"), part(false, "Подарки"), part(true, "Еда", "Кафе"), part(true, "Дом", "Аренда"), part(false, "Отпуск"))
        val actual = cards.map { card -> card.map { it.first } }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN single ones share a card EXPECT its corners only at the ends`() {
        // Prepare
        val expected = listOf(RowPlace.of(0, 3), RowPlace.of(1, 3), RowPlace.of(2, 3))

        // Do
        val actual = cards(part(false, "Кот"), part(false, "Подарки"), part(false, "Связь")).single().map { it.second }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a folded group stands between single ones EXPECT it alone in its card`() {
        // Prepare
        val expected = listOf(listOf("Кот"), listOf("Еда"), listOf("Отпуск"))

        // Do
        val actual = cards(part(false, "Кот"), part(true, "Еда"), part(false, "Отпуск")).map { card -> card.map { it.first } }

        // Check
        assertEquals(expected, actual)
    }
}
