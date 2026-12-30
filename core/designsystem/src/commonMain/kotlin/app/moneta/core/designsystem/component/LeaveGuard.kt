package app.moneta.core.designsystem.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/** An open editor, as [MtLeaveGuard] sees it. */
interface MtGuardedForm {
    /** Something typed would be lost. Read at the moment of leaving. */
    val dirty: Boolean

    /** Starts saving; answered, now or later, by [MtLeaveGuard.saved] or [MtLeaveGuard.failed]. */
    fun save()

    /** Closes the editor, dropping what was typed. */
    fun close()

    /** A write the editor started itself is under way: moves wait for it, see [MtLeaveGuard.written]. */
    val writing: Boolean get() = false
}

/**
 * Asks before a move that would lose what was typed. One per shell. The open editor [attach]es itself; every move that
 * may close it goes through [leave]. While [asking], the editor shows the question and answers with [save], [discard]
 * or [stay].
 */
@Stable
class MtLeaveGuard {
    private var form by mutableStateOf<MtGuardedForm?>(null)
    private var pending by mutableStateOf<(() -> Unit)?>(null)
    private var passing = 0

    /** The editor whose own write is over: it is about to close and has nothing to lose. */
    private var done: MtGuardedForm? = null

    /** An editor is on screen, changed or not. */
    val formOpen: Boolean get() = form != null

    private val inputs = mutableListOf<() -> Boolean>()

    /** The open editor has something typed, or is being saved. */
    val formTyped: Boolean get() = form?.dirty == true || saving

    /**
     * A field of a screen ([MtTypedText]) holds a text not written yet. For whoever drops the whole page: a move inside
     * the app does not ask about it, such a field writes its text as it leaves.
     */
    val fieldTyped: Boolean get() = inputs.any { it() }

    internal fun watch(typed: () -> Boolean): () -> Unit {
        inputs += typed
        return { inputs -= typed }
    }

    /** The open editor is being written: a move asked for now follows the write. */
    val isWriting: Boolean get() = saving || form?.writing == true

    /** A move is held back: by the question, a save or the editor's own write. */
    val moveWaiting: Boolean get() = pending != null

    /** A move waits for the answer. */
    var asking by mutableStateOf(false)
        private set

    /** [save] was called and is not answered yet. */
    var saving by mutableStateOf(false)
        private set

    /** The waiting question is [form]'s to show: it is the editor attached now. */
    fun asksAbout(form: MtGuardedForm): Boolean = asking && this.form === form

    fun attach(form: MtGuardedForm) {
        this.form = form
        done = null
        reset()
    }

    /** A waiting move is dropped. Does nothing if another editor has taken the place of [form]. */
    fun detach(form: MtGuardedForm) {
        if (this.form !== form) return
        this.form = null
        reset()
    }

    /** Runs [move] at once if nothing would be lost, otherwise after the answer. Of several moves the last one waits. */
    fun leave(move: () -> Unit) {
        if (passing > 0 || (form != null && form === done)) {
            move()
            return
        }
        val writing = form?.writing == true
        if (!writing && form?.dirty != true) {
            pending = null
            asking = false
            pass(move)
            return
        }
        pending = move
        // A save under way answers for itself: the move follows it.
        if (!saving && !writing) asking = true
    }

    /** Runs [move] without asking, as do the calls of [leave] made from inside it. */
    fun pass(move: () -> Unit) {
        passing++
        try {
            move()
        } finally {
            passing--
        }
    }

    /** «Сохранить», of the editor or of the question. */
    fun save() {
        val open = form ?: return
        asking = false
        if (saving) return
        saving = true
        open.save()
    }

    /**
     * [form] is saved. If a move waits, the editor closes and the move runs; otherwise [show] shows the result. Ignored
     * when another editor is open by now.
     */
    fun saved(form: MtGuardedForm, show: () -> Unit = {}) {
        val open = this.form
        if (open != null && open !== form) return
        val move = pending
        reset()
        pass {
            if (move == null) {
                show()
            } else {
                form.close()
                move()
            }
        }
    }

    /**
     * The write of an editor that saves on its own is over: [close] closes it, then the move that waited, if any, runs.
     */
    fun written(close: () -> Unit) {
        val move = pending
        reset()
        done = form
        pass {
            close()
            move?.invoke()
        }
    }

    /** [form] is not saved: the user stays to correct it. */
    fun failed(form: MtGuardedForm) {
        if (this.form === form) reset()
    }

    /** «Не сохранять», or the editor's own «Отмена»: closes it and runs the waiting move. */
    fun discard() {
        val open = form ?: return
        val move = pending
        reset()
        pass {
            open.close()
            move?.invoke()
        }
    }

    /** «Остаться». */
    fun stay() {
        pending = null
        asking = false
    }

    private fun reset() {
        pending = null
        asking = false
        saving = false
    }
}

/** A field outside the editors with a text of its own: see [MtLeaveGuard.fieldTyped]. */
@Composable
fun MtTypedText(typed: () -> Boolean) {
    val guard = LocalLeaveGuard.current ?: return
    val current by rememberUpdatedState(typed)
    DisposableEffect(guard) { onDispose(guard.watch { current() }) }
}

/** `null` — no shell around (previews): moves are not guarded. */
val LocalLeaveGuard = staticCompositionLocalOf<MtLeaveGuard?> { null }
