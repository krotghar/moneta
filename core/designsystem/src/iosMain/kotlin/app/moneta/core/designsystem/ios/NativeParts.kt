package app.moneta.core.designsystem.ios

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitInteropInteractionMode
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import platform.UIKit.UIAction
import platform.UIKit.UIButton
import platform.UIKit.UIButtonTypeCustom
import platform.UIKit.UIControlEventValueChanged
import platform.UIKit.UIImage
import platform.UIKit.UIMenu
import platform.UIKit.UIMenuElementState
import platform.UIKit.UISegmentedControl
import platform.UIKit.setAccessibilityLabel

/** A line of a system menu. */
class MenuChoice(val title: String, val selected: Boolean, val symbol: String? = null, val run: () -> Unit)

@OptIn(ExperimentalComposeUiApi::class)
private val overlay = UIKitInteropProperties(interactionMode = UIKitInteropInteractionMode.NonCooperative, placedAsOverlay = true)

/** [content] with a system menu on a tap: a clear button of UIKit lies over it. [label] — for VoiceOver. */
@Composable
fun MenuAnchor(label: String, choices: List<MenuChoice>, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val current by rememberUpdatedState(choices)
    Box(modifier) {
        content()
        UIKitView(
            factory = {
                UIButton.buttonWithType(UIButtonTypeCustom).apply { showsMenuAsPrimaryAction = true }
            },
            modifier = Modifier.matchParentSize(),
            update = { button ->
                button.setAccessibilityLabel(label)
                button.menu = UIMenu.menuWithChildren(
                    current.map { choice ->
                        UIAction.actionWithTitle(choice.title, choice.symbol?.let { UIImage.systemImageNamed(it) }, identifier = null) { choice.run() }
                            .apply { state = if (choice.selected) UIMenuElementState.UIMenuElementStateOn else UIMenuElementState.UIMenuElementStateOff }
                    },
                )
            },
            properties = overlay,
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
        update = { control -> if (control.selectedSegmentIndex.toInt() != selected) control.selectedSegmentIndex = selected.toLong() },
        properties = overlay,
    )
}
