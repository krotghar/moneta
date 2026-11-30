package app.moneytracker.feature.imports.ui.text

import app.moneytracker.feature.imports.FetchErrorUi
import app.moneytracker.feature.imports.ImportFailure
import app.moneytracker.imports.zenmoney.model.EntityKind
import app.moneytracker.imports.zenmoney.model.ImportWarningKind
import app.moneytracker.imports.zenmoney.model.SkipReason
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class ImportTextsTest {

    @Test
    fun `WHEN skip reason text requested for every entity EXPECT no blank text`() {
        // Prepare
        val expected = emptyList<String>()

        // Do
        val actual = SkipReason.entries.flatMap { reason ->
            EntityKind.entries.map { entity -> reason.text(entity) }
        }.filter { it.isBlank() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN skip reason texts compared EXPECT all different`() {
        // Prepare
        val expected = SkipReason.entries.size

        // Do
        val actual = SkipReason.entries.map { it.text(EntityKind.OPERATION) }.toSet().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account currency locked text requested for operations EXPECT other text than for accounts`() {
        // Prepare
        val account = SkipReason.ACCOUNT_CURRENCY_LOCKED.text(EntityKind.ACCOUNT)

        // Do
        val operation = SkipReason.ACCOUNT_CURRENCY_LOCKED.text(EntityKind.OPERATION)

        // Check
        assertNotEquals(account, operation)
    }

    @Test
    fun `WHEN warning texts requested EXPECT no blank text`() {
        // Prepare
        val expected = emptyList<ImportWarningKind>()

        // Do
        val actual = ImportWarningKind.entries.filter { it.text().isBlank() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN fetch error texts requested EXPECT no blank text`() {
        // Prepare
        val expected = emptyList<FetchErrorUi>()

        // Do
        val actual = FetchErrorUi.entries.filter { it.text().isBlank() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN failure titles and texts requested EXPECT no blank text`() {
        // Prepare
        val expected = emptyList<ImportFailure>()

        // Do
        val actual = ImportFailure.entries.filter { it.title().isBlank() || it.text().isBlank() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN entity titles requested EXPECT no blank text`() {
        // Prepare
        val expected = emptyList<EntityKind>()

        // Do
        val actual = EntityKind.entries.filter { it.title().isBlank() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN plural form requested EXPECT russian form by count`() {
        // Prepare
        val counts = listOf(0, 1, 2, 5, 11, 12, 21, 22, 25, 111)
        val expected = listOf("many", "one", "few", "many", "many", "many", "one", "few", "many", "many")

        // Do
        val actual = counts.map { pluralRu(it, "one", "few", "many") }

        // Check
        assertEquals(expected, actual)
    }
}
