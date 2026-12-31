package app.moneta.core.designsystem.undo

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@OptIn(ExperimentalCoroutinesApi::class)
class UndoHistoryTest {

    @Test
    fun `WHEN an edit of a phone is taken back or refused EXPECT its messages marked so and the others not`() = runTest {
        // Prepare
        val history = UndoHistory()
        history.record("с широкого окна") {}
        history.record("отказ", onPhone = true) { throw UndoRefused("Поздно", partial = true) }
        history.record("с телефона", onPhone = true) {}
        val expected = listOf(true, true, true, false)

        // Do
        val actual = listOf(history.notice.value?.onPhone) + List(3) {
            history.undoLast()
            history.notice.value?.onPhone
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edits are undone one after another EXPECT each time said what came back`() = runTest {
        // Prepare
        val history = UndoHistory()
        history.record("Удалено: Кафе") {}
        history.record("Кафе: 45 000", undone = "Вернули: Кафе, 45 000 → 40 000") {}
        val expected = listOf("Вернули: Кафе, 45 000 → 40 000" to false, "Отменено · Удалено: Кафе" to false)

        // Do
        val actual = List(2) {
            history.undoLast()
            history.notice.value?.let { it.text to it.canUndo }
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN undone EXPECT done said by the notice whatever its text and not by a failed one`() = runTest {
        // Prepare
        val history = UndoHistory()
        history.record("удаление") { throw UndoRefused("Поздно", partial = true) }
        history.record("скрытие", undone = "Счёт снова в списке") {}
        val expected = listOf("Счёт снова в списке" to true, "Поздно" to false)

        // Do
        val actual = List(2) {
            history.undoLast()
            history.notice.value?.let { it.text to it.done }
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an edit is made while another is undone EXPECT its own message kept`() = runTest {
        // Prepare
        val history = UndoHistory()
        val gate = CompletableDeferred<Unit>()
        history.record("первая") { gate.await() }
        val expected = "вторая" to true

        // Do
        launch { history.undoLast() }
        runCurrent()
        history.record("вторая") {}
        gate.complete(Unit)
        runCurrent()
        val actual = history.notice.value?.let { it.text to it.canUndo }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN undone twice EXPECT the last edit first`() = runTest {
        // Prepare
        val history = UndoHistory()
        val undone = mutableListOf<String>()
        history.record("первая") { undone += "первая" }
        history.record("вторая") { undone += "вторая" }
        val expected = listOf("вторая", "первая")

        // Do
        history.undoLast()
        history.undoLast()
        val actual = undone

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an edit is recorded EXPECT its text offered to undo`() = runTest {
        // Prepare
        val history = UndoHistory()
        val expected = "Категория: Кафе" to true

        // Do
        history.record("Категория: Кафе") {}
        val actual = history.notice.value?.let { it.text to it.canUndo }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more than 60 edits are recorded EXPECT only the last 60 undone`() = runTest {
        // Prepare
        val history = UndoHistory()
        val undone = mutableListOf<Int>()
        repeat(61) { i -> history.record("$i") { undone += i } }
        val expected = (60 downTo 1).toList()

        // Do
        repeat(61) { history.undoLast() }
        val actual = undone

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an older message is undone EXPECT that edit and not the last one and not again`() = runTest {
        // Prepare
        val history = UndoHistory()
        val undone = mutableListOf<String>()
        history.record("первая") { undone += "первая" }
        val first = history.notice.value!!
        history.record("вторая") { undone += "вторая" }
        val expected = listOf("первая", "вторая")

        // Do
        history.undo(first)
        history.undoLast()
        history.undoLast()
        val actual = undone

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the message is pressed twice EXPECT the edit undone once`() = runTest {
        // Prepare
        val history = UndoHistory()
        var calls = 0
        val gate = CompletableDeferred<Unit>()
        history.record("правка") {
            gate.await()
            calls++
        }
        val notice = history.notice.value!!
        val expected = 1

        // Do
        launch { history.undo(notice) }
        launch { history.undo(notice) }
        runCurrent()
        gate.complete(Unit)
        runCurrent()
        val actual = calls

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the caller is cancelled while undoing EXPECT the edit undone to the end`() = runTest {
        // Prepare
        val history = UndoHistory()
        val gate = CompletableDeferred<Unit>()
        var done = false
        history.record("правка") {
            gate.await()
            done = true
        }
        val job = launch { history.undo(history.notice.value!!) }
        runCurrent()
        val expected = true

        // Do
        job.cancel()
        runCurrent()
        gate.complete(Unit)
        runCurrent()
        val actual = done

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the second undo is faster EXPECT it still applied after the first`() = runTest {
        // Prepare
        val history = UndoHistory()
        val undone = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        history.record("первая") { undone += "первая" }
        history.record("вторая") {
            gate.await()
            undone += "вторая"
        }
        val expected = listOf("вторая", "первая")

        // Do
        launch { history.undoLast() }
        launch { history.undoLast() }
        runCurrent()
        gate.complete(Unit)
        runCurrent()
        val actual = undone

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN undoing fails EXPECT a message without undo`() = runTest {
        // Prepare
        val history = UndoHistory()
        history.record("правка") { error("changed by the family") }
        val expected = "Не удалось вернуть" to false

        // Do
        history.undoLast()
        val actual = history.notice.value?.let { it.text to it.canUndo }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN undoing fails EXPECT the step dropped`() = runTest {
        // Prepare
        val history = UndoHistory()
        var calls = 0
        history.record("правка") {
            calls++
            error("changed by the family")
        }
        val expected = 1

        // Do
        history.undoLast()
        history.undoLast()
        val actual = calls

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the undo is cancelled inside EXPECT the cancellation and no failure message`() = runTest {
        // Prepare
        val history = UndoHistory()
        history.record("правка") { throw CancellationException("closed") }
        val expected = null

        // Do
        assertFailsWith<CancellationException> { history.undoLast() }
        val actual = history.notice.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the message is dismissed EXPECT it gone and the edit still undoable`() = runTest {
        // Prepare
        val history = UndoHistory()
        var calls = 0
        history.record("правка") { calls++ }
        val expected = null to 1

        // Do
        history.dismiss(history.notice.value!!)
        val message = history.notice.value
        history.undoLast()
        val actual = message to calls

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an old message is dismissed EXPECT the newer one kept`() = runTest {
        // Prepare
        val history = UndoHistory()
        history.record("первая") {}
        val first = history.notice.value!!
        history.record("вторая") {}
        val expected = "вторая"

        // Do
        history.dismiss(first)
        val actual = history.notice.value?.text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN cleared EXPECT no message and nothing to undo`() = runTest {
        // Prepare
        val history = UndoHistory()
        var calls = 0
        history.record("правка") { calls++ }
        val expected = null to 0

        // Do
        history.clear()
        history.undoLast()
        val actual = history.notice.value to calls

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN cleared while an undo waits its turn EXPECT it not run`() = runTest {
        // Prepare
        val history = UndoHistory()
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        history.record("первая") { calls++ }
        history.record("вторая") { gate.await() }
        launch { history.undoLast() }
        launch { history.undoLast() }
        runCurrent()
        val expected = 0

        // Do
        history.clear()
        gate.complete(Unit)
        runCurrent()
        val actual = calls

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an undo is refused EXPECT its reason and the step kept to try again`() = runTest {
        // Prepare
        val history = UndoHistory()
        var taken = true
        var undone = 0
        history.record("Удалено") { if (taken) throw UndoRefused("Не вернуть: «Кафе» уже есть") else undone++ }
        val expected = Triple("Не вернуть: «Кафе» уже есть", true, 1)

        // Do
        history.undoLast()
        val refusal = history.notice.value!!
        taken = false
        history.undo(refusal)
        history.undoLast()
        val actual = Triple(refusal.text, refusal.isRetry, undone)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the last undo is refused EXPECT the next one takes the edit before it`() = runTest {
        // Prepare
        val history = UndoHistory()
        val tried = mutableListOf<String>()
        history.record("первая") { tried += "первая" }
        history.record("вторая") {
            tried += "вторая"
            throw UndoRefused("Не вернуть")
        }
        val expected = listOf("вторая", "первая", "вторая")

        // Do
        repeat(3) { history.undoLast() }
        val actual = tried

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an undo is partial EXPECT its text and no second try`() = runTest {
        // Prepare
        val history = UndoHistory()
        var tries = 0
        history.record("Объединено") {
            tries++
            throw UndoRefused("Возвращено не всё: 2", partial = true)
        }
        val expected = Triple("Возвращено не всё: 2", false, 1)

        // Do
        history.undoLast()
        val notice = history.notice.value!!
        history.undoLast()
        val actual = Triple(notice.text, notice.canUndo, tries)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the history is cleared during a refused undo EXPECT neither the message nor the step`() = runTest {
        // Prepare
        val history = UndoHistory()
        val gate = CompletableDeferred<Unit>()
        var tries = 0
        history.record("Удалено") {
            tries++
            gate.await()
            throw UndoRefused("Не вернуть")
        }
        val expected = null to 1

        // Do
        launch { history.undoLast() }
        runCurrent()
        history.clear()
        gate.complete(Unit)
        runCurrent()
        history.undoLast()
        val actual = history.notice.value to tries

        // Check
        assertEquals(expected, actual)
    }
}
