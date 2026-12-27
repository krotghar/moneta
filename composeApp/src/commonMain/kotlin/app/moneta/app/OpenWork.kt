package app.moneta.app

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** What the shell has open, for a page that has to be loaded again: [startSection] is where the shell opens. */
@Stable
class OpenWork(internal val startSection: Int? = null) {
    /** The section on screen; `null` while there is no shell. */
    var section: Int? = null
        internal set

    internal var isFormTyped: () -> Boolean = { false }
    internal var isFieldTyped: () -> Boolean = { false }

    internal var closed by mutableStateOf(false)
        private set

    /** Takes the shell off the screen, as a change of the section does: the cells write what is typed in them. */
    fun close() {
        closed = true
    }
}
