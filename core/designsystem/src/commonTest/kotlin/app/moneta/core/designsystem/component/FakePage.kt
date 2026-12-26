package app.moneta.core.designsystem.component

import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.text.TextRange

internal class FakeElement(override var text: String? = null, override var selection: TextRange? = null) : PageElement

/**
 * A page without a browser: the focus, the frames and the events are moved by the test. A key nobody took reaches Compose
 * only while its canvas or a field has the focus of the page: after a field leaves that is often nobody.
 */
internal class FakePage(override val isApple: Boolean = false) : KeyPage {
    private val owners = mutableListOf<KeyOwner>()
    private val frames = mutableListOf<() -> Unit>()

    override var active: PageElement? = FakeElement()
    override var now = 0.0
    val listening: Int get() = owners.size

    override fun listen(owner: KeyOwner): () -> Unit {
        owners += owner
        return { owners -= owner }
    }

    override fun onFrame(action: () -> Unit) {
        frames += action
    }

    fun frame(millis: Double = 16.0) {
        now += millis
        val due = frames.toList()
        frames.clear()
        due.forEach { it() }
    }

    /** Whether Compose hears what nobody took. */
    var isHeard = false
    var toCompose: (PageKey) -> Unit = {}
    var event: (PageKey) -> KeyEvent = { error("No events in this test") }

    override fun eventOf(key: PageKey): KeyEvent = event(key)

    /** `true` — the page took it. */
    fun press(key: PageKey): Boolean = owners.toList().any { it.onKey(key) }.also { if (!it && isHeard) toCompose(key) }

    fun press(vararg keys: String) = keys.forEach { press(PageKey(it)) }

    fun input(input: PageInput): Boolean = owners.toList().any { it.onInput(input) }

    fun paste(text: String): Boolean {
        press(PageKey("v", "KeyV", ctrl = true))
        return input(PageInput(PASTE, text))
    }

    /** `true` — Compose is not to hear of it. */
    fun moveCursor(): Boolean = owners.toList().any { it.onCursor() }

    fun compose() = owners.toList().forEach { it.onOther() }
}
