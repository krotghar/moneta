@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class, InternalComposeUiApi::class)

package app.moneta.core.designsystem.component

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.text.TextRange

internal actual fun platformKeyPage(): KeyPage? = BrowserPage

private object BrowserPage : KeyPage {
    override val active: PageElement? get() = activeElement()?.let(::BrowserElement)
    override val isApple: Boolean = isApplePlatform()

    override val now: Double get() = pageTime()

    override fun listen(owner: KeyOwner): () -> Unit {
        val listeners = listenPage(
            onKey = { key, code, keyCode, shift, ctrl, meta, alt, composing, repeat, down ->
                owner.onKey(PageKey(key, code, keyCode, shift, ctrl, meta, alt, composing, repeat, down))
            },
            onInput = { type, data, composing -> owner.onInput(PageInput(type, data, composing)) },
            onCursor = owner::onCursor,
            onOther = owner::onOther,
        )
        return { forgetPage(listeners) }
    }

    override fun onFrame(action: () -> Unit) = requestFrame(action)

    override fun eventOf(key: PageKey): KeyEvent = KeyEvent(
        key = composeKeyOf(key),
        type = if (key.down) KeyEventType.KeyDown else KeyEventType.KeyUp,
        codePoint = if (key.key.length == 1) key.key[0].code else 0,
        isCtrlPressed = key.ctrl,
        isMetaPressed = key.meta,
        isAltPressed = key.alt,
        isShiftPressed = key.shift,
    )
}

private class BrowserElement(private val element: JsAny) : PageElement {
    override val text: String? get() = inputText(element)
    override val selection: TextRange?
        get() {
            val start = selectionEdge(element, true)
            return if (start < 0) null else TextRange(start, selectionEdge(element, false))
        }
}

/** On `window`, in the capture phase: before the listeners of Compose. */
private fun listenPage(
    onKey: (String, String, Int, Boolean, Boolean, Boolean, Boolean, Boolean, Boolean, Boolean) -> Boolean,
    onInput: (String, String?, Boolean) -> Boolean,
    onCursor: () -> Boolean,
    onOther: () -> Unit,
): JsAny = js(
    """(() => {
    const take = (event) => {
        event.preventDefault();
        event.stopImmediatePropagation();
    };
    const tell = (event) => onKey(
        event.key, event.code, event.keyCode, event.shiftKey, event.ctrlKey, event.metaKey, event.altKey,
        event.isComposing, event.repeat, event.type === 'keydown',
    );
    const muteRelease = (code) => {
        const release = (event) => {
            if (event.code !== code) return;
            // A key taken and still held: its repeats are for nobody.
            if (event.type === 'keydown' && event.repeat) {
                take(event);
                return;
            }
            if (event.type === 'keyup') {
                take(event);
                tell(event);
            }
            window.removeEventListener('keyup', release, true);
            window.removeEventListener('keydown', release, true);
        };
        window.addEventListener('keyup', release, true);
        window.addEventListener('keydown', release, true);
    };
    const keydown = (event) => {
        if (!tell(event)) return;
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

private fun pageTime(): Double = js("performance.now()")

private fun requestFrame(action: () -> Unit): Unit = js("{ requestAnimationFrame(() => action()); }")

private fun isApplePlatform(): Boolean = js("/Mac|iPhone|iPad/.test(navigator.platform)")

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
