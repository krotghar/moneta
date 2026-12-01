package app.moneytracker.app.navigation

import app.moneytracker.core.navigation.AccountsRoute
import app.moneytracker.core.navigation.OperationEditorRoute
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RepeatNavigationGuardTest {

    private val editorRoute = OperationEditorRoute()
    private val feedEntryId = "feed-entry"
    private val editorEntryId = "editor-entry"

    @Test
    fun `WHEN same route is repeated while the opened screen is on top EXPECT it is rejected`() {
        // Prepare
        val guard = RepeatNavigationGuard()
        guard.remember(editorRoute, editorEntryId)

        // Do
        val actual = guard.allows(editorRoute, editorEntryId)

        // Check
        assertFalse(actual)
    }

    @Test
    fun `WHEN same route is requested after coming back to the original screen EXPECT it is allowed`() {
        // Prepare
        val guard = RepeatNavigationGuard()
        guard.remember(editorRoute, editorEntryId)

        // Do
        val actual = guard.allows(editorRoute, feedEntryId)

        // Check
        assertTrue(actual)
    }

    @Test
    fun `WHEN same route is requested before the first navigation finished EXPECT it is allowed`() {
        // Prepare
        val guard = RepeatNavigationGuard()

        // Do
        val actual = guard.allows(editorRoute, feedEntryId)

        // Check
        assertTrue(actual)
    }

    @Test
    fun `WHEN another route is requested while the opened screen is on top EXPECT it is allowed`() {
        // Prepare
        val guard = RepeatNavigationGuard()
        guard.remember(editorRoute, editorEntryId)

        // Do
        val actual = guard.allows(AccountsRoute, editorEntryId)

        // Check
        assertTrue(actual)
    }
}
