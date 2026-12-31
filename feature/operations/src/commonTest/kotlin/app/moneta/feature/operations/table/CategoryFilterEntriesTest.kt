package app.moneta.feature.operations.table

import androidx.compose.ui.graphics.Color
import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.feature.operations.feed.cafe
import app.moneta.feature.operations.feed.cafeId
import app.moneta.feature.operations.feed.food
import app.moneta.feature.operations.feed.taxi
import kotlin.test.Test
import kotlin.test.assertEquals

class CategoryFilterEntriesTest {

    @Test
    fun `WHEN the filter lists categories EXPECT a group as a header over the whole group and its indented subcategories`() {
        // Prepare
        val expected = listOf("Все категории", "-", "# Еда", "> Вся группа", "> Кафе ✓", "Такси")

        // Do
        val actual = categoryFilterEntries(listOf(food, cafe, taxi), cafeId, colorOf = { Color.Gray }, onPick = {}).map {
            when (it) {
                is MtMenuEntry.Item -> (if (it.indented) "> " else "") + it.text + if (it.selected && it.text != "Все категории") " ✓" else ""
                is MtMenuEntry.Header -> "# ${it.text}"
                MtMenuEntry.Divider -> "-"
            }
        }

        // Check
        assertEquals(expected, actual)
    }
}
