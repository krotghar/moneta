package app.moneta.app.palette

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class ShellOverlay { Palette, Help }

/** What lies over the shell: the quick jump, the list of shortcuts or nothing. */
@Stable
class ShellOverlayState {
    var shown: ShellOverlay? by mutableStateOf(null)
        private set

    fun show(overlay: ShellOverlay) {
        shown = overlay
    }

    fun close() {
        shown = null
    }
}
