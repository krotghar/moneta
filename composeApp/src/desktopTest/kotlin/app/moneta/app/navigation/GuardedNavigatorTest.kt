package app.moneta.app.navigation

import app.moneta.core.designsystem.component.MtGuardedForm
import app.moneta.core.designsystem.component.MtLeaveGuard
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.Route
import app.moneta.core.navigation.SyncRoute
import kotlin.test.Test
import kotlin.test.assertEquals

private class TypedForm : MtGuardedForm {
    override var dirty = true
    var closed = 0

    override fun save() = Unit

    override fun close() {
        closed++
    }
}

private class RecordingNavigator : Navigator {
    var backs = 0
    val opened = mutableListOf<Route>()

    override fun navigateTo(route: Route) {
        opened += route
    }

    override fun navigateBack() {
        backs++
    }
}

class GuardedNavigatorTest {
    private val guard = MtLeaveGuard()
    private val recording = RecordingNavigator()
    private val navigator = GuardedNavigator(recording, guard)

    @Test
    fun `WHEN back leaves an editor with something typed EXPECT the question and no move`() {
        // Prepare
        guard.attach(TypedForm())
        val expected = true to 0

        // Do
        navigator.navigateBack()
        val actual = guard.asking to recording.backs

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the question of back is answered with discard EXPECT the editor closed and one move`() {
        // Prepare
        val form = TypedForm()
        guard.attach(form)
        navigator.navigateBack()
        val expected = 1 to 1

        // Do
        guard.discard()
        val actual = form.closed to recording.backs

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a screen is opened over an editor with something typed EXPECT no question`() {
        // Prepare
        guard.attach(TypedForm())
        val expected = false to listOf<Route>(SyncRoute)

        // Do
        navigator.navigateTo(SyncRoute)
        val actual = guard.asking to recording.opened

        // Check
        assertEquals(expected, actual)
    }
}
