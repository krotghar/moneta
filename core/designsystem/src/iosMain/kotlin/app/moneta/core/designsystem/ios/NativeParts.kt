package app.moneta.core.designsystem.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PlatformImeOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitInteropInteractionMode
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import platform.UIKit.UIAction
import platform.UIKit.UIButton
import platform.UIKit.UIButtonTypeCustom
import platform.UIKit.UIColor
import platform.UIKit.UIControlEventValueChanged
import platform.UIKit.UIImage
import platform.UIKit.UIMenu
import platform.UIKit.UIMenuElement
import platform.UIKit.UIMenuElementState.UIMenuElementStateOff
import platform.UIKit.UIMenuElementState.UIMenuElementStateOn
import platform.UIKit.UISegmentedControl
import platform.UIKit.UIStepper
import platform.UIKit.UISwitch
import platform.UIKit.setAccessibilityLabel

/** A line of a system menu; with [children] — a submenu, and [run] is not used. */
class MenuChoice(
    val title: String,
    val selected: Boolean,
    val symbol: String? = null,
    val children: List<MenuChoice> = emptyList(),
    val run: () -> Unit = {},
)

private fun MenuChoice.element(): UIMenuElement {
    val image = symbol?.let { UIImage.systemImageNamed(it) }
    if (children.isNotEmpty()) {
        return UIMenu.menuWithTitle(title, image, identifier = null, options = 0u, children = children.map { it.element() })
    }
    return UIAction.actionWithTitle(title, image, identifier = null) { run() }
        .apply { state = if (selected) UIMenuElementStateOn else UIMenuElementStateOff }
}

@OptIn(ExperimentalComposeUiApi::class)
private val overlay = UIKitInteropProperties(
    interactionMode = UIKitInteropInteractionMode.NonCooperative,
    isNativeAccessibilityEnabled = true,
    placedAsOverlay = true,
)

/** For a part inside a row that scrolls sideways: a drag that starts on it belongs to the row. */
@OptIn(ExperimentalComposeUiApi::class)
private val scrolledOverlay = UIKitInteropProperties(
    interactionMode = UIKitInteropInteractionMode.Cooperative(),
    isNativeAccessibilityEnabled = true,
    placedAsOverlay = true,
)

/**
 * [content] with a system menu on a tap: a clear button of UIKit lies over it. [label] — for VoiceOver, [scrolled] — it is a part
 * of a row that scrolls sideways.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun MenuAnchor(label: String, choices: List<MenuChoice>, modifier: Modifier = Modifier, scrolled: Boolean = false, content: @Composable () -> Unit) {
    val current by rememberUpdatedState(choices)
    Box(modifier) {
        Box(Modifier.clearAndSetSemantics {}) { content() }
        UIKitView(
            factory = {
                UIButton.buttonWithType(UIButtonTypeCustom).apply { showsMenuAsPrimaryAction = true }
            },
            modifier = Modifier.matchParentSize(),
            update = { button ->
                button.setAccessibilityLabel(label)
                button.menu = UIMenu.menuWithChildren(current.map { it.element() })
            },
            properties = if (scrolled) scrolledOverlay else overlay,
        )
    }
}

/** The system segmented control: its glass thumb cannot be drawn in Compose. */
@Composable
fun NativeSegments(titles: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val select by rememberUpdatedState(onSelect)
    val action = remember {
        UIAction.actionWithHandler { action -> (action?.sender as? UISegmentedControl)?.let { select(it.selectedSegmentIndex.toInt()) } }
    }
    UIKitView(
        factory = {
            UISegmentedControl(items = titles).apply { addAction(action, forControlEvents = UIControlEventValueChanged) }
        },
        modifier = modifier.fillMaxWidth().height(36.dp),
        update = { control ->
            titles.forEachIndexed { index, title ->
                if (control.titleForSegmentAtIndex(index.toULong()) != title) control.setTitle(title, forSegmentAtIndex = index.toULong())
            }
            if (control.selectedSegmentIndex.toInt() != selected) control.selectedSegmentIndex = selected.toLong()
        },
        properties = overlay,
    )
}

/** A row with the system switch; a touch anywhere in it turns the switch. */
@Composable
fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val change by rememberUpdatedState(onChange)
    val action = remember { UIAction.actionWithHandler { action -> (action?.sender as? UISwitch)?.let { change(it.on) } } }
    val tint = IosTheme.colors.tint
    val on by rememberUpdatedState(checked)
    // VoiceOver has the switch itself.
    PressableRow(onClick = null, Modifier.pointerInput(Unit) { detectTapGestures { change(!on) } }) {
        IosText(title, IosTheme.type.body, IosTheme.colors.label, Modifier.weight(1f).clearAndSetSemantics {})
        UIKitView(
            factory = { UISwitch().apply { addAction(action, forControlEvents = UIControlEventValueChanged) } },
            modifier = Modifier.size(SwitchWidth, SwitchHeight),
            update = { switch ->
                switch.setAccessibilityLabel(title)
                switch.onTintColor = UIColor(red = tint.red.toDouble(), green = tint.green.toDouble(), blue = tint.blue.toDouble(), alpha = 1.0)
                if (switch.on != checked) switch.setOn(checked, animated = true)
            },
            properties = overlay,
        )
    }
}

private val SwitchWidth = 63.dp
private val SwitchHeight = 28.dp

/** A row whose value is chosen in a system menu. */
@Composable
fun MenuRow(title: String, value: String, choices: List<MenuChoice>) = MenuAnchor("$title, $value", choices, Modifier.fillMaxWidth()) {
    ValueRow(title, value, symbol = "chevron.up.chevron.down", onClick = null)
}

/** A row with «−» and «+» of the system; [spoken] — what they change. */
@Composable
fun StepperRow(title: String, spoken: String, onStep: (Int) -> Unit) {
    val step by rememberUpdatedState(onStep)
    val action = remember {
        UIAction.actionWithHandler { action ->
            (action?.sender as? UIStepper)?.let { stepper ->
                val delta = stepper.value.toInt()
                stepper.value = 0.0
                if (delta != 0) step(delta)
            }
        }
    }
    PressableRow(onClick = null) {
        IosText(title, IosTheme.type.body, IosTheme.colors.label, Modifier.weight(1f))
        UIKitView(
            // It counts from zero every time: the value and its bounds are the form's.
            factory = {
                UIStepper().apply {
                    minimumValue = -1.0
                    maximumValue = 1.0
                    addAction(action, forControlEvents = UIControlEventValueChanged)
                }
            },
            modifier = Modifier.size(StepperWidth, StepperHeight),
            update = { it.setAccessibilityLabel(spoken) },
            properties = overlay,
        )
    }
}

private val StepperWidth = 94.dp
private val StepperHeight = 32.dp

/** Text input with the caret, the selection and the menus of iOS. */
@OptIn(ExperimentalComposeUiApi::class)
fun nativeKeyboard(action: ImeAction): KeyboardOptions =
    KeyboardOptions(imeAction = action, platformImeOptions = PlatformImeOptions { usingNativeTextInput(true) })

/** The search field of a list with «Отмена»; [takesFocus] — it has just been opened, not scrolled back into view. */
@Composable
fun SearchField(text: String, onText: (String) -> Unit, placeholder: String, onCancel: () -> Unit, modifier: Modifier = Modifier, takesFocus: () -> Boolean) {
    val colors = IosTheme.colors
    val style = IosTheme.type.body
    val focus = remember { FocusRequester() }
    val keyboard = LocalFocusManager.current
    LaunchedEffect(Unit) { if (takesFocus()) focus.requestFocus() }
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).clip(CircleShape).background(colors.fill).heightIn(min = 44.dp).padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SfSymbol("magnifyingglass", 16f, colors.secondary)
            BasicTextField(
                text,
                onText,
                Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = placeholder },
                textStyle = style.copy(color = colors.label),
                singleLine = true,
                cursorBrush = SolidColor(colors.tint),
                keyboardOptions = nativeKeyboard(ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard.clearFocus() }),
                decorationBox = { field ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (text.isEmpty()) IosText(placeholder, style, colors.tertiary, Modifier.clearAndSetSemantics {}, maxLines = 1)
                        field()
                    }
                },
            )
            if (text.isNotEmpty()) {
                Box(
                    Modifier.size(28.dp).clickable(interactionSource = null, indication = null) { onText("") }.semantics { contentDescription = "Очистить" },
                    contentAlignment = Alignment.Center,
                ) { SfSymbol("xmark.circle.fill", 15f, colors.secondary) }
            }
        }
        Box(
            Modifier.heightIn(min = 44.dp).clickable(interactionSource = null, indication = null, role = Role.Button) {
                keyboard.clearFocus()
                onCancel()
            },
            contentAlignment = Alignment.Center,
        ) { IosText("Отмена", style, colors.tint) }
    }
}
