package app.moneta.core.designsystem.component

import kotlin.test.Test
import kotlin.test.assertEquals

class LeaveGuardTest {

    private class Form(private val log: MutableList<String>, private val name: String = "form") : MtGuardedForm {
        override var dirty = true
        override fun save() {
            log += "$name save"
        }
        override fun close() {
            log += "$name close"
            dirty = false
        }
    }

    private val log = mutableListOf<String>()
    private val guard = MtLeaveGuard()
    private val move = { log += "move"; Unit }

    private fun attached(name: String = "form") = Form(log, name).also(guard::attach)

    @Test
    fun `WHEN there is no form EXPECT the move at once`() {
        // Prepare
        val expected = listOf("move")

        // Do
        guard.leave(move)
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the form is unchanged EXPECT the move at once`() {
        // Prepare
        attached().dirty = false
        val expected = listOf("move")

        // Do
        guard.leave(move)
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the form is changed EXPECT a question and no move`() {
        // Prepare
        attached()
        val expected = true to emptyList<String>()

        // Do
        guard.leave(move)
        val actual = guard.asking to log.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN answered to save EXPECT the move only after the form is saved, instead of showing the result`() {
        // Prepare
        val form = attached()
        guard.leave(move)
        val expected = listOf("form save", "answered", "form close", "move")

        // Do
        guard.save()
        log += "answered"
        guard.saved(form) { log += "show" }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN answered not to save EXPECT the form closed and then the move`() {
        // Prepare
        attached()
        guard.leave(move)
        val expected = listOf("form close", "move")

        // Do
        guard.discard()
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN answered to stay EXPECT no move, even after a later save`() {
        // Prepare
        val form = attached()
        guard.leave(move)
        val expected = listOf("form save", "show")

        // Do
        guard.stay()
        guard.save()
        guard.saved(form) { log += "show" }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN saving fails EXPECT the user left on the form`() {
        // Prepare
        val form = attached()
        guard.leave(move)
        guard.save()
        val expected = Triple(false, false, listOf("form save"))

        // Do
        guard.failed(form)
        val actual = Triple(guard.asking, guard.saving, log.toList())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN saved with no move waiting EXPECT the result shown`() {
        // Prepare
        val form = attached()
        guard.save()
        val expected = listOf("form save", "show")

        // Do
        guard.saved(form) { log += "show" }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN showing the result of a still changed form moves EXPECT no question`() {
        // Prepare
        val form = attached()
        guard.save()
        val expected = listOf("form save", "move")

        // Do
        guard.saved(form) { guard.leave(move) }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN closing the form moves through the guard EXPECT no question`() {
        // Prepare
        val form = object : MtGuardedForm {
            override val dirty = true
            override fun save() = Unit
            override fun close() = guard.leave { log += "closed" }
        }
        guard.attach(form)
        val expected = false to listOf("closed")

        // Do
        guard.discard()
        val actual = guard.asking to log.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the same form is changed again after saving EXPECT it asks and saves again`() {
        // Prepare
        val form = attached()
        repeat(2) {
            guard.save()
            guard.saved(form)
        }
        log.clear()
        val expected = listOf("asked", "form save", "form close", "move")

        // Do
        guard.leave(move)
        if (guard.asking) log += "asked"
        guard.save()
        guard.saved(form)
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the same form is attached again after discarding EXPECT it asks and saves again`() {
        // Prepare
        val form = attached()
        guard.leave(move)
        guard.discard()
        guard.detach(form)
        guard.attach(form)
        form.dirty = true
        log.clear()
        val expected = listOf("asked", "form save", "form close", "move")

        // Do
        guard.leave(move)
        if (guard.asking) log += "asked"
        guard.save()
        guard.saved(form)
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the form is attached again with a save unanswered EXPECT it saves again`() {
        // Prepare
        val form = attached()
        guard.save()
        guard.detach(form)
        guard.attach(form)
        val expected = listOf("form save", "form save")

        // Do
        guard.save()
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two moves come before the answer EXPECT only the last one`() {
        // Prepare
        attached()
        guard.leave { log += "first" }
        guard.leave { log += "second" }
        val expected = listOf("form close", "second")

        // Do
        guard.discard()
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN leaving while a save is under way EXPECT no question and the move after it`() {
        // Prepare
        val form = attached()
        guard.save()
        val expected = Triple(false, listOf("form save"), listOf("form save", "form close", "move"))

        // Do
        guard.leave(move)
        val asking = guard.asking
        val before = log.toList()
        guard.saved(form) { log += "show" }
        val actual = Triple(asking, before, log.toList())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN save is asked twice before the answer EXPECT the form saving once`() {
        // Prepare
        attached()
        val expected = listOf("form save")

        // Do
        guard.save()
        guard.save()
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the form leaves while the question is open EXPECT the question and the move dropped`() {
        // Prepare
        val form = attached()
        guard.leave(move)
        val expected = Triple(false, false, emptyList<String>())

        // Do
        guard.detach(form)
        guard.discard()
        val actual = Triple(guard.asking, guard.formOpen, log.toList())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the old form is detached after the new one is attached EXPECT the new one still guarded`() {
        // Prepare
        val old = attached("old")
        attached("new")
        val expected = true to true

        // Do
        guard.detach(old)
        guard.leave(move)
        val actual = guard.formOpen to guard.asking

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a replaced form answers EXPECT the new one and its question untouched`() {
        // Prepare
        val old = attached("old")
        attached("new")
        guard.leave(move)
        val expected = true to emptyList<String>()

        // Do
        guard.saved(old) { log += "show" }
        guard.failed(old)
        val actual = guard.asking to log.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the editor is writing EXPECT no question and no move yet`() {
        // Prepare
        val form = WritingForm()
        guard.attach(form)
        val expected = false to emptyList<String>()

        // Do
        guard.leave(move)
        val actual = guard.asking to log.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the write is over EXPECT the editor closed and then the waiting move`() {
        // Prepare
        guard.attach(WritingForm())
        guard.leave(move)
        val expected = listOf("close", "move")

        // Do
        guard.written { log += "close" }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the write failed EXPECT the waiting move dropped`() {
        // Prepare
        guard.attach(WritingForm())
        guard.leave(move)
        val expected = listOf("close")

        // Do
        guard.stay()
        guard.written { log += "close" }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    private class WritingForm : MtGuardedForm {
        override val dirty = true
        override val writing = true
        override fun save() = Unit
        override fun close() = Unit
    }
}
