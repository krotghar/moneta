@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package app.moneta.core.designsystem.component

internal actual val capturesPageKeys: Boolean = true

internal actual fun capturePageKeys(isReady: (inputText: String) -> Boolean, onKey: (EarlyKey) -> Unit): () -> Unit =
    CapturedKeys(isReady, onKey)::stop

private class CapturedKeys(private val isReady: (String) -> Boolean, private val onKey: (EarlyKey) -> Unit) {
    private val before = activeElement()

    /** The element behind the field; `null` until it is there. */
    private var input: JsAny? = null

    /** The field is hearing something of its own: what is pressed meanwhile. */
    private var waiting: ArrayDeque<EarlyKey>? = null
    private var turn = 0
    private val listeners = listenPage(
        onKey = { key, shift -> take(earlyKeyOf(key, shift)) },
        onText = { take(EarlyKey.Text(it)) },
        onOther = ::giveWay,
    )

    /** `true` — the page is not to hear of it. */
    private fun take(key: EarlyKey): Boolean {
        if (!isOurs()) return false
        waiting?.add(key) ?: onKey(key)
        return true
    }

    private fun giveWay() {
        if (!isOurs() || input == null) return
        if (waiting == null) waiting = ArrayDeque()
        val asked = ++turn
        // The field hears of it with the next frame.
        afterTwoFrames {
            if (asked == turn) {
                val keys = waiting.orEmpty()
                waiting = null
                // A key that ends the field leaves the rest to the next one: it is the business of [onKey].
                keys.forEach(onKey)
            }
        }
    }

    /** Whether a key pressed now is for this field. */
    private fun isOurs(): Boolean {
        val active = activeElement()
        if (input == null && !isSame(active, before) && inputText(active)?.let(isReady) == true) input = active
        return input == null || isSame(active, input)
    }

    fun stop() {
        turn++
        forgetPage(listeners)
    }
}

private fun earlyKeyOf(key: String, shift: Boolean): EarlyKey = when (key) {
    "Escape" -> EarlyKey.Escape
    "Enter" -> EarlyKey.Enter(shift)
    "Tab" -> EarlyKey.Tab(shift)
    "Backspace" -> EarlyKey.Backspace
    "ArrowUp" -> EarlyKey.Up
    "ArrowDown" -> EarlyKey.Down
    else -> EarlyKey.Text(key)
}

/**
 * Before Compose hears them: on `window`, in the capture phase. A callback returns `true` when it took the key, and then
 * its release is not heard either. An on-screen keyboard, a dictation or a tool may type without `keydown`: there
 * `beforeinput` is the first to come; a taken `keydown` has none. [onOther] — a key or an input the field hears itself.
 */
private fun listenPage(onKey: (String, Boolean) -> Boolean, onText: (String) -> Boolean, onOther: () -> Unit): JsAny = js(
    """(() => {
    const known = ['Escape', 'Enter', 'Tab', 'Backspace', 'ArrowUp', 'ArrowDown'];
    const modifiers = ['Shift', 'Control', 'Alt', 'Meta', 'CapsLock', 'Fn'];
    const take = (event) => {
        event.preventDefault();
        event.stopImmediatePropagation();
    };
    const muteRelease = (code) => {
        const release = (event) => {
            if (event.code !== code) return;
            if (event.type === 'keyup') take(event);
            window.removeEventListener('keyup', release, true);
            window.removeEventListener('keydown', release, true);
        };
        window.addEventListener('keyup', release, true);
        window.addEventListener('keydown', release, true);
    };
    const keydown = (event) => {
        if (modifiers.includes(event.key)) return;
        const plain = !event.isComposing && !event.ctrlKey && !event.metaKey && !event.altKey;
        if (!plain || (event.key.length !== 1 && !known.includes(event.key))) {
            onOther();
            return;
        }
        if (!onKey(event.key, event.shiftKey)) return;
        take(event);
        if (event.key.length !== 1) muteRelease(event.code);
    };
    const beforeinput = (event) => {
        if (!event.isComposing && event.inputType === 'insertText' && event.data) {
            if (onText(event.data)) take(event);
        } else if (!event.isComposing && event.inputType === 'deleteContentBackward') {
            if (onKey('Backspace', false)) take(event);
        } else {
            onOther();
        }
    };
    const composition = () => onOther();
    const listeners = { keydown, beforeinput, compositionstart: composition, compositionend: composition };
    for (const type in listeners) window.addEventListener(type, listeners[type], true);
    return listeners;
})()""",
)

private fun forgetPage(listeners: JsAny): Unit =
    js("{ for (const type in listeners) window.removeEventListener(type, listeners[type], true); }")

private fun afterTwoFrames(action: () -> Unit): Unit = js("{ requestAnimationFrame(() => requestAnimationFrame(() => action())); }")

private fun isSame(one: JsAny?, other: JsAny?): Boolean = js("one === other")

/** Through the shadow root Compose keeps its canvas and its hidden input in. */
private fun activeElement(): JsAny? = js(
    """(() => {
    let active = document.activeElement;
    while (active && active.shadowRoot && active.shadowRoot.activeElement) active = active.shadowRoot.activeElement;
    return active;
})()""",
)

/** The text of [element]; `null` — it is not an input. */
private fun inputText(element: JsAny?): String? = js(
    """(() => {
    if (!element) return null;
    if (element.isContentEditable) return element.textContent;
    return element instanceof HTMLInputElement || element instanceof HTMLTextAreaElement ? element.value : null;
})()""",
)
