package app.moneta.core.designsystem.ios

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.verticalScrollAxisRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PlatformImeOptions
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitInteropInteractionMode
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import app.moneta.core.designsystem.component.rememberTypedText
import app.moneta.core.designsystem.icon.MtIcon
import kotlinx.coroutines.flow.collectLatest
import platform.UIKit.UIAction
import platform.UIKit.UIColor
import platform.UIKit.UIControlEventValueChanged
import platform.UIKit.UIKeyboardTypeNumbersAndPunctuation
import platform.UIKit.UISwitch
import platform.UIKit.setAccessibilityLabel

/** Which field has the cursor and where it is, so that the keyboard does not lie over it. */
@Stable
private class FieldInView {
    var form: LayoutCoordinates? = null
    var viewport by mutableStateOf(0f)
    var field by mutableStateOf<LayoutCoordinates?>(null)

    /** The bottom of the field from the top of the form, in pixels. */
    fun bottom(): Float? {
        val inside = form?.takeIf { it.isAttached } ?: return null
        val focused = field?.takeIf { it.isAttached } ?: return null
        return inside.localBoundingBoxOf(focused, clipBounds = false).bottom
    }
}

private val LocalFieldInView = staticCompositionLocalOf<FieldInView?> { null }

private const val FIELD_GAP = 16f

/** What a number is typed with besides digits; spaces come with a pasted one. */
private const val NUMBER_SIGNS = ",.-\u2212"

/** A long value leaves room for the name of its line. */
private val VALUE_WIDTH = 210.dp

/** A long name wraps: the field next to it has to show an amount on the narrowest screen. */
private val NAME_WIDTH = 180.dp

@OptIn(ExperimentalComposeUiApi::class)
private val control = UIKitInteropProperties(
    interactionMode = UIKitInteropInteractionMode.NonCooperative,
    isNativeAccessibilityEnabled = true,
    placedAsOverlay = true,
)

/** A form under the native scroll of [link]: the field with the cursor is brought above the keyboard. */
@Composable
fun FormColumn(link: ScrollLink, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val density = LocalDensity.current.density
    val view = remember { FieldInView() }
    LaunchedEffect(view, link) {
        snapshotFlow { Triple(view.field, view.viewport, link.bottomInset) }.collectLatest {
            val bottom = (view.bottom() ?: return@collectLatest) / density + FIELD_GAP
            val hidden = link.topInset + bottom - link.offset - (view.viewport / density - link.bottomInset)
            if (hidden > 0) link.onScrollRequest((link.offset + hidden).toDouble(), true)
        }
    }
    CompositionLocalProvider(LocalFieldInView provides view) {
        val max = { (link.contentHeight + link.topInset + link.bottomInset - view.viewport / density).coerceAtLeast(0.0).toFloat() }
        val scrolls = Modifier.semantics {
            verticalScrollAxisRange = ScrollAxisRange({ link.offset * density }, { max() * density })
            scrollBy { _, y ->
                link.onScrollRequest((link.offset + y / density).coerceIn(0f, max()).toDouble(), true)
                true
            }
        }
        Box(modifier.fillMaxSize().then(scrolls).onSizeChanged { view.viewport = it.height.toFloat() }) {
            LinkedColumn(link) {
                Column(Modifier.padding(bottom = 24.dp).onGloballyPositioned { view.form = it }) { content() }
            }
        }
    }
}

/** The rows of one group of a form; `null` rows are left out. */
@Composable
fun FormGroup(vararg rows: (@Composable () -> Unit)?, title: String? = null) {
    val shown = rows.filterNotNull()
    if (shown.isEmpty()) return
    Column {
        if (title != null) GroupHeader(title, null) else Box(Modifier.padding(top = 16.dp))
        shown.forEachIndexed { index, row -> GroupCell(RowPlace.of(index, shown.size)) { row() } }
    }
}

/** The name on the left and what is chosen on the right; with a large text the value goes under the name. */
@Composable
private fun TitleAndValue(title: String, subtitle: String?, value: String, valueColor: Color, titleColor: Color, end: @Composable () -> Unit) {
    val type = IosTheme.type
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            WordsText(title, type.body, titleColor)
            if (subtitle != null) WordsText(subtitle, type.subheadline.tabular(), IosTheme.colors.secondary)
            if (type.large && value.isNotEmpty()) WordsText(value, type.body.tabular(), valueColor)
        }
        if (!type.large && value.isNotEmpty()) {
            IosText(value, type.body.tabular().copy(textAlign = TextAlign.End), valueColor, Modifier.widthIn(max = VALUE_WIDTH), maxLines = 2)
        }
        end()
    }
}

/** A line that shows [value]; with [onClick] it opens something, [chevron] — a step deeper. */
@Composable
fun ValueRow(
    title: String,
    value: String,
    onClick: (() -> Unit)? = null,
    subtitle: String? = null,
    chevron: Boolean = onClick != null,
    valueColor: Color = IosTheme.colors.secondary,
    titleColor: Color = IosTheme.colors.label,
) {
    val spoken = listOfNotNull(title, spokenAmount(value).ifEmpty { null }, subtitle?.let(::spokenAmount)).joinToString(", ")
    PressableRow(onClick, Modifier.spokenRow(spoken, onClick = onClick)) {
        TitleAndValue(title, subtitle, value, valueColor, titleColor) {
            if (chevron) MtIcon("chevron_right", size = 20.dp, tint = IosTheme.colors.tertiary)
        }
    }
}

/** A line of a form that does something: «Скрыть счёт», «Удалить счёт». */
@Composable
fun ActionRow(title: String, destructive: Boolean = false, onClick: () -> Unit) =
    ValueRow(title, "", onClick, chevron = false, titleColor = if (destructive) IosTheme.colors.red else IosTheme.colors.tint)

/** One of several, from a system menu. */
@Composable
fun MenuRow(title: String, value: String, choices: List<MenuChoice>) {
    MenuAnchor("$title, $value", choices) {
        PressableRow(null) {
            TitleAndValue(title, null, value, IosTheme.colors.secondary, IosTheme.colors.label) {
                MtIcon("arrow_drop_down", size = 20.dp, tint = IosTheme.colors.tertiary)
            }
        }
    }
}

@Composable
fun SwitchRow(title: String, on: Boolean, onChange: (Boolean) -> Unit) = SwitchRow(title, on, null, onChange)

@Composable
fun SwitchRow(title: String, on: Boolean, subtitle: String?, onChange: (Boolean) -> Unit) {
    PressableRow(null) {
        Column(Modifier.weight(1f).clearAndSetSemantics {}) {
            WordsText(title, IosTheme.type.body, IosTheme.colors.label)
            if (subtitle != null) WordsText(subtitle, IosTheme.type.subheadline.tabular(), IosTheme.colors.secondary)
        }
        IosSwitch(listOfNotNull(title, subtitle?.let(::spokenAmount)).joinToString(", "), on, onChange = onChange)
    }
}

/** The system switch: its glass knob cannot be drawn in Compose. A new [turn] puts it back to [on], also when [on] is the same. */
@Composable
fun IosSwitch(title: String, on: Boolean, turn: Int = 0, onChange: (Boolean) -> Unit) {
    val change by rememberUpdatedState(onChange)
    val tint = IosTheme.colors.tint
    val action = remember { UIAction.actionWithHandler { action -> (action?.sender as? UISwitch)?.let { change(it.on) } } }
    val wanted = turn to on
    UIKitView(
        factory = { UISwitch().apply { addAction(action, forControlEvents = UIControlEventValueChanged) } },
        modifier = Modifier.size(63.dp, 28.dp),
        update = { switch ->
            switch.setAccessibilityLabel(title)
            switch.onTintColor = UIColor(red = tint.red.toDouble(), green = tint.green.toDouble(), blue = tint.blue.toDouble(), alpha = 1.0)
            if (switch.on != wanted.second) switch.setOn(wanted.second, animated = true)
        },
        properties = control,
    )
}

enum class FieldKeyboard { Text, Number, Decimal, Signed }

@OptIn(ExperimentalComposeUiApi::class)
private fun options(keyboard: FieldKeyboard): KeyboardOptions = when (keyboard) {
    FieldKeyboard.Text -> nativeKeyboard(ImeAction.Done).copy(capitalization = KeyboardCapitalization.Sentences)
    FieldKeyboard.Number -> nativeKeyboard(ImeAction.Done).copy(keyboardType = KeyboardType.Number)
    FieldKeyboard.Decimal -> nativeKeyboard(ImeAction.Done).copy(keyboardType = KeyboardType.Decimal)
    FieldKeyboard.Signed -> nativeKeyboard(ImeAction.Done).copy(
        platformImeOptions = PlatformImeOptions { keyboardType(UIKeyboardTypeNumbersAndPunctuation) },
    )
}

/** A field typed on the system keyboard. [wrong] — what stands in it cannot be saved. */
@Composable
fun FieldRow(
    title: String,
    text: String,
    onText: (String) -> Unit,
    placeholder: String = "",
    keyboard: FieldKeyboard = FieldKeyboard.Text,
    transformation: VisualTransformation = VisualTransformation.None,
    wrong: Boolean = false,
    takesFocus: Boolean = false,
    subtitle: String? = null,
    onFocus: (Boolean) -> Unit = {},
    onDone: () -> Unit = {},
) {
    val typing = rememberTypedText(text)
    val shown = typing.shown
    val colors = IosTheme.colors
    val type = IosTheme.type
    val view = LocalFieldInView.current
    val focus = LocalFocusManager.current
    val requester = remember { FocusRequester() }
    var place by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var focused by remember { mutableStateOf(false) }
    if (takesFocus) LaunchedEffect(Unit) { requester.requestFocus() }
    val name = @Composable {
        Column(Modifier.clearAndSetSemantics {}) {
            WordsText(title, type.body, colors.label)
            if (subtitle != null) WordsText(subtitle, type.subheadline.tabular(), colors.secondary)
        }
    }
    val field = @Composable { modifier: Modifier ->
        val align = if (type.large) TextAlign.Start else TextAlign.End
        BasicTextField(
            shown,
            { typed ->
                val taken = if (keyboard == FieldKeyboard.Text) typed else typed.filter { it.isDigit() || it in NUMBER_SIGNS }
                typing.type(taken)
                onText(taken)
            },
            modifier
                .focusRequester(requester)
                .semantics { contentDescription = listOfNotNull(title, subtitle?.let(::spokenAmount), placeholder.takeIf { shown.isEmpty() && it.length > 1 }?.let(::spokenAmount)).joinToString(", ") }
                .onFocusChanged {
                    if (it.isFocused) view?.field = place else if (focused && view?.field === place) view?.field = null
                    if (focused != it.isFocused) onFocus(it.isFocused)
                    focused = it.isFocused
                },
            textStyle = type.body.tabular().copy(color = if (wrong) colors.red else if (focused) colors.label else colors.secondary, textAlign = align),
            singleLine = true,
            cursorBrush = SolidColor(colors.tint),
            keyboardOptions = remember(keyboard) { options(keyboard) },
            keyboardActions = KeyboardActions(onDone = {
                focus.clearFocus()
                onDone()
            }),
            visualTransformation = transformation,
            decorationBox = { inner ->
                Box(contentAlignment = if (type.large) Alignment.CenterStart else Alignment.CenterEnd) {
                    if (shown.isEmpty() && placeholder.isNotEmpty()) {
                        IosText(placeholder, type.body.tabular().copy(textAlign = align), colors.tertiary, Modifier.clearAndSetSemantics {}, maxLines = 1)
                    }
                    inner()
                }
            },
        )
    }
    // A touch anywhere in the row; VoiceOver goes to the field itself.
    val row = Modifier
        .fillMaxWidth()
        .onGloballyPositioned {
            place = it
            if (focused) view?.field = it
        }
        .pointerInput(requester) { detectTapGestures { requester.requestFocus() } }
        .heightIn(min = IosMetrics.RowHeight)
        .padding(horizontal = IosMetrics.Margin, vertical = 8.dp)
    if (type.large) {
        Column(row) {
            name()
            field(Modifier.fillMaxWidth())
        }
    } else {
        Row(row, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.widthIn(max = NAME_WIDTH)) { name() }
            field(Modifier.weight(1f))
        }
    }
}

/** A low row of a card: the sign and what stands beside it. */
@Composable
fun IconRow(symbol: String, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) = Row(
    modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 14.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    MtIcon(symbol, size = 20.dp, tint = IosTheme.colors.secondary)
    content()
}

/** A field of text in an [IconRow]: [title] stands in it while it is empty. */
@Composable
fun IconFieldRow(symbol: String, title: String, text: String, onText: (String) -> Unit, onFocus: (Boolean) -> Unit, onDone: () -> Unit) {
    val typing = rememberTypedText(text)
    val colors = IosTheme.colors
    val type = IosTheme.type.body
    val focus = LocalFocusManager.current
    val requester = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    IconRow(symbol, Modifier.pointerInput(requester) { detectTapGestures { requester.requestFocus() } }) {
        BasicTextField(
            typing.shown,
            {
                typing.type(it)
                onText(it)
            },
            Modifier
                .weight(1f)
                .focusRequester(requester)
                .semantics { contentDescription = title }
                .onFocusChanged {
                    if (focused != it.isFocused) onFocus(it.isFocused)
                    focused = it.isFocused
                },
            textStyle = type.copy(color = colors.label),
            singleLine = true,
            cursorBrush = SolidColor(colors.tint),
            keyboardOptions = remember { options(FieldKeyboard.Text) },
            keyboardActions = KeyboardActions(onDone = {
                focus.clearFocus()
                onDone()
            }),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (typing.shown.isEmpty()) IosText(title, type, colors.secondary, Modifier.clearAndSetSemantics {}, maxLines = 1)
                    inner()
                }
            },
        )
    }
}
