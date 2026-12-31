package app.moneta.core.designsystem.undo

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

private const val STEPS_KEPT = 60
private const val FAILED_TEXT = "Не удалось вернуть"

/**
 * Thrown by an undo that could not do its work; [text] is shown to the user. By default nothing was taken back, and the
 * step stays in the history. [partial] — a part was taken back: the step is done.
 */
class UndoRefused(val text: String, val partial: Boolean = false) : Exception(text)

/** For the start of an undo: refuses with [reason] unless it is [possible]. */
inline fun undoOnlyIf(possible: Boolean, reason: () -> String) {
    if (!possible) throw UndoRefused(reason())
}

internal class UndoStep(val undone: String, val onPhone: Boolean, val undo: suspend () -> Unit) {
    var refused = false
}

/** A message to show. Every one is a new instance, so a repeated text is a new message with its own time on screen. */
class UndoNotice internal constructor(
    val text: String,
    internal val step: UndoStep?,
    /** The edit is taken back: nothing went wrong. */
    val done: Boolean = false,
    /** Of an edit made on a phone: a narrow window shows it too. */
    val onPhone: Boolean = step?.onPhone == true,
) {
    /** `false` — the message of an undo, done or failed: there is nothing to offer. */
    val canUndo: Boolean get() = step != null

    /** The undo was refused and can be tried again, by the button only: Ctrl/Cmd+Z goes on to the edits before it. */
    val isRetry: Boolean = step?.refused == true
}

/** What can be taken back, the last [STEPS_KEPT] edits, in memory only. Call from the main thread. */
class UndoHistory {
    private val steps = ArrayDeque<UndoStep>()
    private val running = Mutex()
    private var generation = 0

    private val _notice = MutableStateFlow<UndoNotice?>(null)
    val notice: StateFlow<UndoNotice?> = _notice.asStateFlow()

    /** Call after the edit is written. [undone] is shown once it is taken back: it may be seen from another section. */
    fun record(text: String, undone: String? = null, onPhone: Boolean = false, undo: suspend () -> Unit) {
        val step = UndoStep(undone ?: "Отменено · $text", onPhone, undo)
        steps.addLast(step)
        if (steps.size > STEPS_KEPT) steps.removeFirst()
        _notice.value = UndoNotice(text, step)
    }

    /** Ctrl/Cmd+Z. A refused step does not stand in the way of the edits before it: it is tried again after them. */
    suspend fun undoLast() {
        val step = steps.lastOrNull { !it.refused } ?: steps.lastOrNull() ?: return
        steps.remove(step)
        run(step)
    }

    /** «Вернуть» of a message: that very edit, not the last one. Does nothing if it is already taken back. */
    suspend fun undo(notice: UndoNotice) {
        val step = notice.step ?: return
        if (steps.remove(step)) run(step)
    }

    /** The message has been on screen long enough, or was closed. The edit stays in the history. */
    fun dismiss(notice: UndoNotice) {
        _notice.compareAndSet(notice, null)
    }

    fun clear() {
        generation++
        steps.clear()
        _notice.value = null
    }

    /** [step] is already out of [steps], so nothing runs it twice. */
    private suspend fun run(step: UndoStep) {
        if (_notice.value?.step === step) _notice.value = null
        val asked = generation
        // The caller's scope may go with the message: an edit half taken back would be lost.
        withContext(NonCancellable) {
            // In the order asked: two undos of one field must not overtake each other.
            running.withLock {
                if (asked != generation) return@withLock
                try {
                    step.undo()
                    // An edit made meanwhile keeps its «Вернуть».
                    val shown = _notice.value
                    if (asked == generation && (shown == null || !shown.canUndo || shown.isRetry)) _notice.value = UndoNotice(step.undone, null, done = true, onPhone = step.onPhone)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: UndoRefused) {
                    if (asked != generation) return@withLock
                    if (!e.partial) {
                        step.refused = true
                        steps.addLast(step)
                    }
                    _notice.value = UndoNotice(e.text, step.takeUnless { e.partial }, onPhone = step.onPhone)
                } catch (e: Throwable) {
                    // Throwable: a failure in the browser's database is not an Exception.
                    if (asked == generation) _notice.value = UndoNotice(FAILED_TEXT, null, onPhone = step.onPhone)
                }
            }
        }
    }
}
