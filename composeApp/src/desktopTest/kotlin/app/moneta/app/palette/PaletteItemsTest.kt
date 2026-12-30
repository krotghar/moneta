package app.moneta.app.palette

import app.moneta.core.navigation.AnalyticsCompareRoute
import app.moneta.core.navigation.AnalyticsRecurringRoute
import app.moneta.core.navigation.EnvelopeDetailsRoute
import kotlin.test.Test
import kotlin.test.assertEquals

private val account = PaletteAccount("Карта", "1 000 ֏", negative = false, open = {})
private val envelope = PaletteEnvelope("Продукты", "500 ֏", negative = false, EnvelopeDetailsRoute("id", "2026-12"))

class PaletteItemsTest {

    @Test
    fun `WHEN there are accounts and envelopes EXPECT four blocks in their order`() {
        // Prepare
        val expected = listOf("Действия", "Разделы", "Счета", "Конверты")

        // Do
        val actual = paletteGroups(0, listOf(account), listOf(envelope)).map { it.title }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the budget is not started EXPECT no block of envelopes`() {
        // Prepare
        val expected = listOf("Действия", "Разделы", "Счета")

        // Do
        val actual = paletteGroups(0, listOf(account), emptyList()).map { it.title }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations wait for a category EXPECT their count beside the sorting out`() {
        // Prepare
        val expected = listOf(null, "3", null, null, "?")

        // Do
        val actual = paletteGroups(3, emptyList(), emptyList()).first().items.map { it.trailing }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN asked for the actions EXPECT the new operation first and the list of shortcuts last`() {
        // Prepare
        val expected = listOf(
            PaletteTarget.NewOperation,
            PaletteTarget.Root(BUDGET_SECTION),
            PaletteTarget.Theme,
            PaletteTarget.Help,
        )

        // Do
        val actual = paletteGroups(0, emptyList(), emptyList()).first().items.map { it.target }
            .filterNot { it is PaletteTarget.Open }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there is a report form EXPECT its line found by any of the words for a problem`() {
        // Prepare
        val words = listOf("проблема", "ошибка", "сообщить")
        val expected = words.associateWith { listOf(PaletteTarget.Report) }

        // Do
        val items = paletteGroups(0, emptyList(), emptyList(), report = true).flatMap { it.items }
        val actual = words.associateWith { word ->
            items.filter { "${it.title} ${it.keywords}".contains(word, ignoreCase = true) }.map { it.target }
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a report is searched by a word of its former name EXPECT it found`() {
        // Prepare
        val former = mapOf(
            "подписки" to AnalyticsRecurringRoute,
            "обычным" to AnalyticsCompareRoute,
        )
        val expected = former.mapValues { listOf(PaletteTarget.Open(ANALYTICS_SECTION, it.value)) }

        // Do
        val items = paletteGroups(0, emptyList(), emptyList()).flatMap { it.items }
        val actual = former.mapValues { (word, _) ->
            items.filter { "${it.title} ${it.keywords}".contains(word, ignoreCase = true) }.map { it.target }
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there is no report form EXPECT no line for it`() {
        // Prepare
        val expected = emptyList<PaletteItem>()

        // Do
        val actual = paletteGroups(0, emptyList(), emptyList(), report = false).flatMap { it.items }
            .filter { it.target == PaletteTarget.Report }

        // Check
        assertEquals(expected, actual)
    }
}
