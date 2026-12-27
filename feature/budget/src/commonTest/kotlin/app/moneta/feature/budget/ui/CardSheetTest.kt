package app.moneta.feature.budget.ui

import app.moneta.core.model.category.CategoryId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.uuid.Uuid

private val envelope = BudgetSheet.Envelope(CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000201")))

class CardSheetTest {

    @Test
    fun `WHEN month is before the start EXPECT no card for Свободно`() {
        // Do
        val actual = cardSheet(BudgetSheet.Free, hasFree = false)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN month is before the start EXPECT envelope card kept`() {
        // Prepare
        val expected: BudgetSheet = envelope

        // Do
        val actual = cardSheet(envelope, hasFree = false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget is running EXPECT card of Свободно shown`() {
        // Prepare
        val expected: BudgetSheet = BudgetSheet.Free

        // Do
        val actual = cardSheet(BudgetSheet.Free, hasFree = true)

        // Check
        assertEquals(expected, actual)
    }
}
