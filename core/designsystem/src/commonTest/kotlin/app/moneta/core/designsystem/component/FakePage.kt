package app.moneta.core.designsystem.component

import androidx.compose.ui.text.TextRange

internal class FakeElement(override var text: String? = null, override var selection: TextRange? = null) : PageElement

/** A page without a browser: the focus, the frames and the events are moved by the test. */
internal class FakePage(override val isApple: Boolean = false) : KeyPage {
    private class Listener(
        val onKey: (PageKey) -> Boolean,
        val onInput: (PageInput) -> Boolean,
        val onCursor: () -> Boolean,
        val onOther: () -> Unit,
    )

    private val listeners = mutableListOf<Listener>()
    private val frames = mutableListOf<() -> Unit>()

    override var active: PageElement? = FakeElement()
    val listening: Int get() = listeners.size

    override fun listen(onKey: (PageKey) -> Boolean, onInput: (PageInput) -> Boolean, onCursor: () -> Boolean, onOther: () -> Unit): () -> Unit {
        val listener = Listener(onKey, onInput, onCursor, onOther)
        listeners += listener
        return { listeners -= listener }
    }

    override fun onFrame(action: () -> Unit) {
        frames += action
    }

    fun frame() {
        val due = frames.toList()
        frames.clear()
        due.forEach { it() }
    }

    /** What Compose does with a key nobody took. */
    var toCompose: (PageKey) -> Unit = {}

    override fun send(key: PageKey) {
        if (!press(key)) toCompose(key)
    }

    /** `true` — the page took it. The first listener to take an event hides it from the others. */
    fun press(key: PageKey): Boolean = listeners.toList().any { it.onKey(key) }

    fun press(vararg keys: String) = keys.forEach { press(PageKey(it)) }

    fun input(input: PageInput): Boolean = listeners.toList().any { it.onInput(input) }

    fun paste(text: String): Boolean {
        press(PageKey("v", "KeyV", ctrl = true))
        return input(PageInput(PASTE, text))
    }

    /** `true` — Compose is not to hear of it. */
    fun moveCursor(): Boolean = listeners.toList().any { it.onCursor() }

    fun compose() = listeners.toList().forEach { it.onOther() }
}
