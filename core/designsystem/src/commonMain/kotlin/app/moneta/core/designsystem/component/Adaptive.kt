package app.moneta.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.key
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Radius
import app.moneta.core.designsystem.theme.Spacing

/** Narrowest window that gets the wide layout: the M3 «expanded» width, rail 80 + list 360 + detail 400. */
val WideLayoutMinWidth: Dp = 840.dp

/** Lower windows stay narrow: a phone turned to landscape is 800–930 wide but only 360–430 high. */
val WideLayoutMinHeight: Dp = 480.dp

/** Size of the app window. [isWide] — side rail and two columns instead of the bottom bar and one column. */
@Immutable
data class WindowLayout(val width: Dp, val height: Dp) {
    val isWide: Boolean get() = width >= WideLayoutMinWidth && height >= WideLayoutMinHeight
}

/** The window size set by [MtWindowLayout]; without it the layout is narrow (feature previews, tests). */
val LocalWindowLayout = staticCompositionLocalOf { WindowLayout(0.dp, 0.dp) }

@Composable
fun isWideLayout(): Boolean = LocalWindowLayout.current.isWide

/** Measures the space it is given and provides it as [LocalWindowLayout] to [content]. */
@Composable
fun MtWindowLayout(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    BoxWithConstraints(modifier) {
        CompositionLocalProvider(LocalWindowLayout provides WindowLayout(maxWidth, maxHeight)) { content() }
    }
}

/** How [MtAdaptiveSheet] shows on a wide window. */
enum class SheetWideStyle {
    /** Centered, up to 560 wide: choices, explanations, short forms. */
    Dialog,

    /** Full height at the right edge, 400 wide: long forms and editors next to the list they change. */
    SidePanel,
}

/**
 * A modal sheet that fits the window: a bottom sheet on a narrow one, a dialog or a right side panel
 * ([wideStyle]) on a wide one. Same colors and shape as the sheets of the app; [content] starts right at the top, as in
 * `ModalBottomSheet` (`DialogSystemBars()` is already called). Dismissed by the scrim, back, Esc.
 *
 * [sheetState] and [showDragHandle] are used by the bottom sheet only: on a wide window `sheetState.hide()` has nothing
 * to animate — close by [onDismissRequest]'s state change there.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MtAdaptiveSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    wideStyle: SheetWideStyle = SheetWideStyle.Dialog,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    showDragHandle: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MonetaTheme.colors
    if (!isWideLayout()) {
        ModalBottomSheet(
            onDismissRequest = onDismissRequest,
            modifier = modifier,
            sheetState = sheetState,
            shape = MtShapes.sheet,
            containerColor = colors.surfaceContainerLow,
            scrimColor = colors.scrim,
            dragHandle = if (showDragHandle) ({ BottomSheetDefaults.DragHandle() }) else null,
        ) {
            DialogSystemBars()
            content()
        }
        return
    }
    Dialog(onDismissRequest = onDismissRequest, properties = adaptiveSheetDialogProperties(colors.scrim)) {
        DialogSystemBars()
        AdaptiveDialogWindow()
        Box(
            Modifier
                .fillMaxSize()
                .background(if (adaptiveSheetDrawsScrim) colors.scrim else Color.Transparent)
                .pointerInput(onDismissRequest) { detectTapGestures { onDismissRequest() } }
                .windowInsetsPadding(WindowInsets.safeDrawing),
            contentAlignment = if (wideStyle == SheetWideStyle.Dialog) Alignment.Center else Alignment.CenterEnd,
        ) {
            val surface = when (wideStyle) {
                SheetWideStyle.Dialog -> Modifier
                    .padding(Spacing.space6)
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .clip(MtShapes.xl)
                SheetWideStyle.SidePanel -> Modifier
                    .fillMaxHeight()
                    .width(400.dp)
                    .clip(RoundedCornerShape(topStart = Radius.xl, bottomStart = Radius.xl))
            }
            Column(
                modifier
                    .then(surface)
                    .background(colors.surfaceContainerLow)
                    // Taps inside the sheet must not reach the scrim under it.
                    .pointerInput(Unit) { detectTapGestures() }
                    // In place of the drag handle's gap: content written for a sheet with a handle has no top padding.
                    .padding(top = if (showDragHandle) Spacing.space4 else 0.dp),
                content = content,
            )
        }
    }
}

/** Dialog window for the wide [MtAdaptiveSheet]: the full window, with the [scrim] drawn by the platform where it can. */
internal expect fun adaptiveSheetDialogProperties(scrim: Color): DialogProperties

/**
 * The sheet draws the scrim itself where the dialog window has none of our colour (Android dims by its own amount). On
 * desktop and web the platform scrim fades in apart from the content, which the dialog scales in.
 */
internal expect val adaptiveSheetDrawsScrim: Boolean

/** Inside the wide [MtAdaptiveSheet] window: drops the platform dim behind it where there is one (Android). */
@Composable
internal expect fun AdaptiveDialogWindow()

/** Default sizes of [MtListDetail]. */
object MtListDetailDefaults {
    val ListWidth: Dp = 360.dp
}

/**
 * List and detail. On a narrow window only [list] is shown: opening an item navigates to its screen, as before. On a
 * wide one the list keeps [listWidth] at the left and the detail of [selected] fills the rest; with nothing selected —
 * [placeholder]. The detail is keyed by [selected]: state inside it is not carried from one item to the next.
 */
@Composable
fun <T : Any> MtListDetail(
    selected: T?,
    list: @Composable () -> Unit,
    detail: @Composable (T) -> Unit,
    modifier: Modifier = Modifier,
    listWidth: Dp = MtListDetailDefaults.ListWidth,
    placeholder: @Composable () -> Unit = {},
) {
    if (!isWideLayout()) {
        Box(modifier.fillMaxSize()) { list() }
        return
    }
    Row(modifier.fillMaxSize()) {
        Box(Modifier.width(listWidth).fillMaxHeight()) { list() }
        VerticalDivider(color = MonetaTheme.colors.outlineVariant)
        Box(Modifier.weight(1f).fillMaxHeight()) {
            if (selected == null) placeholder() else key(selected) { detail(selected) }
        }
    }
}

/** The detail column of [MtListDetail] with nothing selected: an icon and a hint in the middle. */
@Composable
fun MtListDetailPlaceholder(text: String, modifier: Modifier = Modifier, icon: String = "arrow_back") {
    val colors = MonetaTheme.colors
    Column(
        modifier.fillMaxSize().padding(Spacing.space8),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.space3, Alignment.CenterVertically),
    ) {
        MtIcon(icon, size = 48.dp, tint = colors.onSurfaceVariant)
        Text(
            text,
            style = MonetaTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 320.dp),
        )
    }
}
