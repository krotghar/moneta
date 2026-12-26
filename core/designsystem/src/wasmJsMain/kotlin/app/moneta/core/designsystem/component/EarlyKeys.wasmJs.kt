@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package app.moneta.core.designsystem.component

internal actual fun capturePageKeys(isReady: (inputText: String) -> Boolean, onKey: (EarlyKey) -> Unit): () -> Unit {
    val before = activeElement()
    var stop: () -> Unit = {}
    val listener = listenKeys { key, shift ->
        val input = inputTextOtherThan(before)
        if (input != null && isReady(input)) {
            stop()
            return@listenKeys false
        }
        onKey(
            when (key) {
                "Escape" -> EarlyKey.Escape
                "Enter" -> EarlyKey.Enter(shift)
                "Tab" -> EarlyKey.Tab(shift)
                "Backspace" -> EarlyKey.Backspace
                "ArrowUp" -> EarlyKey.Up
                "ArrowDown" -> EarlyKey.Down
                else -> EarlyKey.Text(key)
            },
        )
        true
    }
    stop = { forgetKeys(listener) }
    return stop
}

/** Before Compose hears them: on `window`, in the capture phase. [onKey] returns `true` when it took the key. */
private fun listenKeys(onKey: (String, Boolean) -> Boolean): JsAny = js(
    """(() => {
    const known = ['Escape', 'Enter', 'Tab', 'Backspace', 'ArrowUp', 'ArrowDown'];
    const listener = (event) => {
        if (event.isComposing || event.ctrlKey || event.metaKey || event.altKey) return;
        if (event.key.length !== 1 && !known.includes(event.key)) return;
        if (!onKey(event.key, event.shiftKey)) return;
        event.preventDefault();
        event.stopImmediatePropagation();
    };
    window.addEventListener('keydown', listener, true);
    return listener;
})()""",
)

private fun forgetKeys(listener: JsAny): Unit = js("window.removeEventListener('keydown', listener, true)")

/** Through the shadow root Compose keeps its canvas and its hidden input in. */
private fun activeElement(): JsAny? = js(
    """(() => {
    let active = document.activeElement;
    while (active && active.shadowRoot && active.shadowRoot.activeElement) active = active.shadowRoot.activeElement;
    return active;
})()""",
)

/** The text of the focused input; `null` while it is [before] or none. */
private fun inputTextOtherThan(before: JsAny?): String? = js(
    """(() => {
    let active = document.activeElement;
    while (active && active.shadowRoot && active.shadowRoot.activeElement) active = active.shadowRoot.activeElement;
    if (!active || active === before) return null;
    if (active.isContentEditable) return active.textContent;
    return active instanceof HTMLInputElement || active instanceof HTMLTextAreaElement ? active.value : null;
})()""",
)
