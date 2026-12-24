package app.moneta.connector.categories

import kotlin.test.Test
import kotlin.test.assertEquals

class SimilarNamesTest {
    @Test
    fun `WHEN names are compared EXPECT the same words, a subset and a typo to be similar`() {
        // Prepare
        val pairs = listOf(
            "Ёлка" to "елка",
            "🍕 Еда!" to "еда",
            "Дом, ремонт" to "Ремонт дом",
            "Еда" to "Еда вне дома",
            "Такси" to "Такса",
            "Продукты" to "Прадукты",
            "Развлечения" to "Развличеня",
            "🍕" to "🍕",
            "Кот" to "Код",
            "Такси" to "Таска",
            "Продукты" to "Прадуктэ",
            "Еда" to "Дом",
            "🍕" to "🚕",
        )
        val expected = listOf(true, true, true, true, true, true, true, true, false, false, false, false, false)

        // Do
        val actual = pairs.map { (first, second) -> similarNames(first, second) }

        // Check
        assertEquals(expected, actual)
    }
}
