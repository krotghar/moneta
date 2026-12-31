package app.moneta.core.designsystem.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalClipboardManager

/**
 * Ctrl/Cmd+V over an amount typed on the keypad: [onPaste] gets the text of the clipboard. Only while the focus is under
 * the modifier; a text field with the focus takes the text for itself.
 */
@Composable
fun Modifier.amountPaste(onPaste: (String) -> Unit): Modifier {
    val paste by rememberUpdatedState(onPaste)
    val page = keyPage
    if (page != null) {
        var focused by remember { mutableStateOf(false) }
        // A browser gives the clipboard only with its own event, and never to a key.
        DisposableEffect(page) {
            val forget = page.listen(object : KeyOwner {
                override fun onInput(input: PageInput): Boolean {
                    // An input is the one to take it; under a menu or a dialog the amount is out of reach.
                    if (input.type != PASTE || !focused || page.active?.text != null || KeyOwners.isLayered) return false
                    paste(input.data.orEmpty())
                    return true
                }
            })
            onDispose(forget)
        }
        return onFocusChanged { focused = it.hasFocus }
    }
    val clipboard = LocalClipboardManager.current
    return onKeyEvent { event ->
        val asked = event.key == Key.V && (event.isCtrlPressed || event.isMetaPressed) && event.type == KeyEventType.KeyDown
        if (asked) clipboard.getText()?.let { paste(it.text) }
        asked
    }
}
