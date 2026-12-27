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
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.compositionLocalOf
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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Radius
import app.moneta.core.designsystem.theme.Spacing

/** Narrowest window that gets the wide layout: the M3 «expanded» width, rail 80 + list 360 + detail 400. */
val WideLayoutMinWidth: Dp = 840.dp

/** Lower windows stay narrow: a phone turned to landscape is 800–930 wide but only 360–430 high. */
val WideLayoutMinHeight: Dp = 480.dp

/**
 * Steps of the wide layout, each from [minWidth] up: the widths of the side panel and of the card next to the table.
 * Screens branch on these instead of setting thresholds of their own.
 */
enum class WideSize(val minWidth: Dp, val sidebarWidth: Dp, val cardWidth: Dp) {
    Compact(WideLayoutMinWidth, 64.dp, 340.dp),
    Medium(1200.dp, 204.dp, 296.dp),
    Large(1400.dp, 224.dp, 324.dp),
    ExtraLarge(1800.dp, 252.dp, 380.dp),
    ;

    /** The card lies over the table instead of taking room next to it. */
    val cardOverlays: Boolean get() = this == Compact
}

/** Size of the app window. [isWide] — side rail and two columns instead of the bottom bar and one column. */
@Immutable
data class WindowLayout(val width: Dp, val height: Dp) {
    val isWide: Boolean get() = width >= WideLayoutMinWidth && height >= WideLayoutMinHeight

    /** `null` — the phone layout. */
    val size: WideSize? get() = if (isWide) WideSize.entries.last { width >= it.minWidth } else null
}

/** The window size set by [MtWindowLayout]; without it the layout is narrow (feature previews, tests). */
val LocalWindowLayout = compositionLocalOf { WindowLayout(0.dp, 0.dp) }

@Composable
fun isWideLayout(): Boolean = LocalWindowLayout.current.isWide

/** Measures the space it is given and provides it as [LocalWindowLayout] to [content]. */
@Composable
fun MtWindowLayout(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    BoxWithConstraints(modifier) {
        CompositionLocalProvider(LocalWindowLayout provides WindowLayout(maxWidth, maxHeight)) { content() }
    }
}

/** Height of a row or a button that is touched rather than clicked. */
private val TouchTargetHeight: Dp = 44.dp

/** The app is worked with a finger. Follows the platform; previews and tests may provide the other value. */
val LocalTouchInput = staticCompositionLocalOf { platformTouchInput }

internal expect val platformTouchInput: Boolean

/** [height] is what a mouse needs; under a finger it grows to 44 dp. */
@Composable
fun denseHeight(height: Dp): Dp = denseHeight(height, LocalTouchInput.current)

internal fun denseHeight(height: Dp, touch: Boolean): Dp = if (touch) maxOf(height, TouchTargetHeight) else height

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
 * `ModalBottomSheet` (`DialogSystemBars()` is already called). Dismissed by the scrim, back, Esc. Crossing the width with
 * the sheet open moves [content] to another window: keep its state above the sheet (the caller, a view model).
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
    MtOrdinaryKeys()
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
            MtFieldEscape { escape -> Column(escape) { content() } }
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
                .pointerInput(onDismissRequest) { detectTapGestures { onDismissRequest() } },
            contentAlignment = if (wideStyle == SheetWideStyle.Dialog) Alignment.Center else Alignment.CenterEnd,
        ) {
            val surface = when (wideStyle) {
                SheetWideStyle.Dialog -> Modifier
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(Spacing.space6)
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .clip(MtShapes.xl)
                SheetWideStyle.SidePanel -> Modifier
                    .fillMaxHeight()
                    .width(400.dp)
                    .clip(RoundedCornerShape(topStart = Radius.xl, bottomStart = Radius.xl))
            }
            MtFieldEscape { escape ->
                Column(
                    modifier
                        .then(escape)
                        .then(surface)
                        .background(colors.surfaceContainerLow)
                        // Taps inside the sheet must not reach the scrim under it.
                        .pointerInput(Unit) { detectTapGestures() }
                        // The side panel's background goes under the system bars, its content stays inside them.
                        .then(
                            if (wideStyle == SheetWideStyle.SidePanel) {
                                Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.End))
                            } else {
                                Modifier
                            },
                        )
                        // In place of the drag handle's gap: content written for a sheet with a handle has no top padding.
                        .padding(top = if (showDragHandle) Spacing.space4 else 0.dp),
                    content = content,
                )
            }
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
 * [placeholder]. The detail is keyed by [selected]: state inside it is not carried from one item to the next, and it gets a
 * `ViewModelStoreOwner` of its own, so `koinViewModel()` there needs no key.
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
    val wide = isWideLayout()
    val stores = LocalViewModelStoreOwner.current?.let { viewModel { DetailStores() } }
    // Clears the stores of items no longer shown after their detail has left the composition, not during it.
    LaunchedEffect(stores, selected) { stores?.retainOnly(selected) }
    // One place of the list in both layouts: crossing the width keeps its scroll and saved state.
    Row(modifier.fillMaxSize()) {
        Box((if (wide) Modifier.width(listWidth) else Modifier.weight(1f)).fillMaxHeight()) { list() }
        if (!wide) return@Row
        VerticalDivider(color = MonetaTheme.colors.outlineVariant)
        Box(Modifier.weight(1f).fillMaxHeight()) {
            when {
                selected == null -> placeholder()
                stores == null -> key(selected) { detail(selected) }
                else -> key(selected) {
                    CompositionLocalProvider(LocalViewModelStoreOwner provides stores.ownerFor(selected)) { detail(selected) }
                }
            }
        }
    }
}

/**
 * View models of the detail column: one store per shown item, the others cleared by [retainOnly] once another item
 * (or none) is selected, and all when the list screen goes. Kept in the list screen's store, so a rotation does not
 * lose them.
 */
internal class DetailStores : ViewModel() {
    private val owners = mutableMapOf<Any, ViewModelStoreOwner>()

    fun ownerFor(item: Any): ViewModelStoreOwner = owners.getOrPut(item) {
        val store = ViewModelStore()
        object : ViewModelStoreOwner {
            override val viewModelStore = store
        }
    }

    fun retainOnly(item: Any?) {
        val gone = owners.keys.filter { it != item }
        gone.forEach { owners.remove(it)?.viewModelStore?.clear() }
    }

    override fun onCleared() = retainOnly(null)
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
