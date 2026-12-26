@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package app.moneta.core.designsystem.component

import androidx.compose.ui.text.TextRange

internal actual fun platformKeyPage(): KeyPage? = BrowserPage

private object BrowserPage : KeyPage {
    override val active: PageElement? get() = activeElement()?.let(::BrowserElement)
    override val isApple: Boolean = isApplePlatform()

    override fun listen(onKey: (PageKey) -> Boolean, onInput: (PageInput) -> Boolean, onCursor: () -> Boolean, onOther: () -> Unit): () -> Unit {
        val listeners = listenPage(
            onKey = { key, code, keyCode, shift, ctrl, meta, alt, composing -> onKey(PageKey(key, code, keyCode, shift, ctrl, meta, alt, composing)) },
            onInput = { type, data, composing -> onInput(PageInput(type, data, composing)) },
            onCursor = onCursor,
            onOther = onOther,
        )
        return { forgetPage(listeners) }
    }

    override fun onFrame(action: () -> Unit) = requestFrame(action)

    override fun send(key: PageKey) = sendKey(key.key, key.code, key.keyCode, key.shift, key.ctrl, key.meta, key.alt)
}

private class BrowserElement(private val element: JsAny) : PageElement {
    override val text: String? get() = inputText(element)
    override val selection: TextRange?
        get() {
            val start = selectionEdge(element, true)
            return if (start < 0) null else TextRange(start, selectionEdge(element, false))
        }

    override fun equals(other: Any?): Boolean = other is BrowserElement && isSame(element, other.element)
    override fun hashCode(): Int = 0
}

/** On `window`, in the capture phase: before the listeners of Compose. */
private fun listenPage(
    onKey: (String, String, Int, Boolean, Boolean, Boolean, Boolean, Boolean) -> Boolean,
    onInput: (String, String?, Boolean) -> Boolean,
    onCursor: () -> Boolean,
    onOther: () -> Unit,
): JsAny = js(
    """(() => {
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
        const taken = onKey(event.key, event.code, event.keyCode, event.shiftKey, event.ctrlKey, event.metaKey, event.altKey, event.isComposing);
        if (!taken) return;
        take(event);
        if (event.key.length !== 1) muteRelease(event.code);
    };
    const beforeinput = (event) => {
        if (onInput(event.inputType, event.data, event.isComposing)) take(event);
    };
    const paste = (event) => {
        if (event.clipboardData && onInput('paste', event.clipboardData.getData('text/plain'), false)) take(event);
    };
    const selectionchange = (event) => {
        if (onCursor()) event.stopImmediatePropagation();
    };
    const composition = () => onOther();
    const listeners = { keydown, beforeinput, paste, selectionchange, compositionstart: composition, compositionend: composition };
    for (const type in listeners) window.addEventListener(type, listeners[type], true);
    return listeners;
})()""",
)

private fun forgetPage(listeners: JsAny): Unit =
    js("{ for (const type in listeners) window.removeEventListener(type, listeners[type], true); }")

/** `keyCode` is not among what a script may give an event, and Compose reads it. */
private fun sendKey(key: String, code: String, keyCode: Int, shift: Boolean, ctrl: Boolean, meta: Boolean, alt: Boolean): Unit = js(
    """{
    let target = document.activeElement || document.body;
    while (target.shadowRoot && target.shadowRoot.activeElement) target = target.shadowRoot.activeElement;
    for (const type of ['keydown', 'keyup']) {
        const event = new KeyboardEvent(type, {
            key, code, shiftKey: shift, ctrlKey: ctrl, metaKey: meta, altKey: alt, bubbles: true, cancelable: true, composed: true,
        });
        Object.defineProperty(event, 'keyCode', { value: keyCode });
        Object.defineProperty(event, 'which', { value: keyCode });
        target.dispatchEvent(event);
    }
}""",
)

private fun requestFrame(action: () -> Unit): Unit = js("{ requestAnimationFrame(() => action()); }")

private fun isApplePlatform(): Boolean = js("/Mac|iPhone|iPad/.test(navigator.platform)")

private fun isSame(one: JsAny, other: JsAny): Boolean = js("one === other")

/** Through the shadow root Compose keeps its canvas and its hidden input in. */
private fun activeElement(): JsAny? = js(
    """(() => {
    let active = document.activeElement;
    while (active && active.shadowRoot && active.shadowRoot.activeElement) active = active.shadowRoot.activeElement;
    return active;
})()""",
)

/** The text of [element]; `null` — it is not an input. */
private fun inputText(element: JsAny): String? = js(
    """(() => {
    if (element.isContentEditable) return element.textContent;
    return element instanceof HTMLInputElement || element instanceof HTMLTextAreaElement ? element.value : null;
})()""",
)

/** −1 — the element has no selection of its own. */
private fun selectionEdge(element: JsAny, start: Boolean): Int = js(
    """(() => {
    const edge = start ? element.selectionStart : element.selectionEnd;
    return typeof edge === 'number' ? edge : -1;
})()""",
)
