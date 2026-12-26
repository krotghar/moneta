package app.moneta.app.palette

import androidx.compose.ui.input.key.Key
import app.moneta.core.designsystem.component.MtShortcut

/** Ctrl/Cmd+K; Shift+/ and Shift+7 («?» in the two layouts). Without the side panel ([panel]) both are silent. */
internal fun overlayKey(shortcut: MtShortcut, panel: Boolean): ShellOverlay? = when {
    !panel -> null
    shortcut.command -> ShellOverlay.Palette.takeIf { shortcut.key == Key.K && !shortcut.shift }
    shortcut.shift -> ShellOverlay.Help.takeIf { shortcut.key == Key.Slash || shortcut.key == Key.Seven }
    else -> null
}
