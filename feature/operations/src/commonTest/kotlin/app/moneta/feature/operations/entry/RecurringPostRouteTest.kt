package app.moneta.feature.operations.entry

import app.moneta.core.model.recurring.RecurringOperationId
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private const val RULE = "00000000-0000-0000-0000-000000000071"
private val ruleId = RecurringOperationId(Uuid.parse(RULE))
private val sourceToday = LocalDate(2026, 12, 2)

class RecurringPostRouteTest {

    @Test
    fun `WHEN no occurrence date EXPECT the occurrence of the given today`() {
        // Prepare
        val expected = EntryTarget.Post(ruleId, sourceToday)

        // Do
        val actual = postTarget(RULE, null, sourceToday)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN occurrence date is given EXPECT it and not today`() {
        // Prepare
        val expected = EntryTarget.Post(ruleId, LocalDate(2026, 11, 28))

        // Do
        val actual = postTarget(RULE, "2026-11-28", sourceToday)

        // Check
        assertEquals(expected, actual)
    }
}
