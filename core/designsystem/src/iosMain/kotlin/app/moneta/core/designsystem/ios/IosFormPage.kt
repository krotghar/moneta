package app.moneta.core.designsystem.ios

import app.moneta.core.designsystem.text.Words

/** The state of the native bar of a sheet with a form. */
data class IosPageBar(
    val title: String,
    val canSave: Boolean = false,
    /** Something typed would be lost: the sheet asks before it closes. */
    val edited: Boolean = false,
    /** A write is under way: the sheet stays until it ends. */
    val saving: Boolean = false,
    /** There is nothing to save: the sheet has no ✓. */
    val readOnly: Boolean = false,
)

/** A question the native side asks in a sheet of actions; [run] is the answer [confirm]. */
class IosPageQuestion(
    val title: String,
    val confirm: String,
    val destructive: Boolean,
    /** Under the title. */
    val text: String? = null,
    val cancel: () -> Unit = {},
    val cancelTitle: String = "Отмена",
    val run: () -> Unit,
)

/** The system calendar for a form; the days are «2026-12-24», [last] — the last one to choose. */
class IosPageDate(val title: String, val day: String, val last: String?, val onPick: (String) -> Unit)

/** What a page asks of the native sheet or stack it is in. */
interface IosPageHost {
    fun showPageBar(bar: IosPageBar)

    fun showMessage(text: String)

    fun ask(question: IosPageQuestion)

    fun openPageDate(request: IosPageDate)

    /** Done, or there is nothing to show any more. */
    fun close()
}

/** A form in a sheet of its own, for the native `FormSheet`. */
abstract class IosFormPage(protected val host: IosPageHost) : IosScreen() {
    /** ✓ of the bar. */
    abstract fun save()

    /** [run] closes the form without ✓: when it is [edited], the page asks first. */
    protected fun leave(edited: Boolean, run: () -> Unit) =
        if (edited) {
            host.ask(IosPageQuestion(Words.UNSAVED, Words.DISCARD, destructive = false, cancelTitle = Words.STAY, run = run))
        } else {
            run()
        }
}
