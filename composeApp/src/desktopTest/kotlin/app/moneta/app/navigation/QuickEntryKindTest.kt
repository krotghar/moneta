package app.moneta.app.navigation

import kotlin.test.Test
import kotlin.test.assertEquals

class QuickEntryKindTest {

    @Test
    fun `WHEN shortcut extras are read EXPECT the kinds of shortcuts xml and nothing for anything else`() {
        // Prepare
        val extras = listOf("EXPENSE", "INCOME", "TRANSFER", "income", "", null)
        val expected = listOf(QuickEntryKind.EXPENSE, QuickEntryKind.INCOME, QuickEntryKind.TRANSFER, null, null, null)

        // Do
        val actual = extras.map(QuickEntryKind::of)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN widget screen extras are read EXPECT the screens and nothing for anything else`() {
        // Prepare
        val extras = listOf("PACE", "BUDGET", "pace", "x", null)
        val expected = listOf(ScreenEntry.PACE, ScreenEntry.BUDGET, null, null, null)

        // Do
        val actual = extras.map(ScreenEntry::of)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN widget plus extras are read EXPECT the kind with the account and nothing for an unknown kind`() {
        // Prepare
        val extras = listOf("EXPENSE" to "id", "EXPENSE" to null, "x" to "id")
        val expected = listOf(QuickEntry(QuickEntryKind.EXPENSE, "id"), QuickEntry(QuickEntryKind.EXPENSE, null), null)

        // Do
        val actual = extras.map { (kind, accountId) -> quickEntryOf(kind, accountId) }

        // Check
        assertEquals(expected, actual)
    }
}
