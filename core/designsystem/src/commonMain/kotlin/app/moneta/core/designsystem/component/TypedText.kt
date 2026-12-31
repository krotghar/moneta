package app.moneta.core.designsystem.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/**
 * What a field shows. The model answers a letter later than the next one is typed: its answers to what was typed here are
 * passed by, and only a text of its own replaces the field.
 */
internal class TypedText(text: String) {
    var shown by mutableStateOf(text)
        private set
    private val unanswered = ArrayDeque<String>()

    fun type(text: String) {
        if (text == shown) return
        shown = text
        unanswered += text
    }

    fun answer(text: String) {
        val answered = unanswered.indexOf(text)
        if (answered >= 0) {
            // The answers in between may have been passed over.
            repeat(answered + 1) { unanswered.removeFirst() }
        } else if (text != shown) {
            unanswered.clear()
            shown = text
        }
    }
}

@Composable
internal fun rememberTypedText(text: String): TypedText {
    val typed = remember { TypedText(text) }
    LaunchedEffect(text) { typed.answer(text) }
    return typed
}
