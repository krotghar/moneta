package app.moneta.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.withCurrencyGlyphs

/** What the card next to the table shows. Moves through [LocalLeaveGuard], so typed text is not lost silently. */
@Stable
class MtCardState<T : Any> internal constructor(private val value: MutableState<T?>, private val guard: MtLeaveGuard?) {
    /** `null` — the card is closed. */
    val shown: T? get() = value.value

    /** Opens [item]; asks first if an editor has something typed. */
    fun show(item: T) {
        if (item == value.value) {
            // Clicking what is already open answers a waiting question with «stay».
            if (guard?.asking == true) guard.stay()
            return
        }
        leave { value.value = item }
    }

    /** Closes the card; asks first if an editor has something typed. */
    fun close() {
        if (value.value != null) leave { value.value = null }
    }

    /** Without asking: after a save, a deletion, or when the record is gone. */
    fun replace(item: T?) {
        if (guard == null) value.value = item else guard.pass { value.value = item }
    }

    private fun leave(move: () -> Unit) {
        if (guard == null) move() else guard.leave(move)
    }
}

/** A card whose item survives recreation through [saver]. */
@Composable
fun <T : Any> rememberMtCardState(saver: Saver<T?, String>, initial: T? = null): MtCardState<T> {
    val holder = rememberSaveable(
        saver = Saver<MutableState<T?>, String>(
            save = { state -> with(saver) { save(state.value) } },
            restore = { mutableStateOf(saver.restore(it)) },
        ),
    ) { mutableStateOf(initial) }
    return rememberMtCardState(holder)
}

/** A card over a state the screen keeps itself. */
@Composable
fun <T : Any> rememberMtCardState(state: MutableState<T?>): MtCardState<T> {
    val guard = LocalLeaveGuard.current
    return remember(state, guard) { MtCardState(state, guard) }
}

/** Closes the card around; `null` outside of one. */
private val LocalCardClose = staticCompositionLocalOf<(() -> Unit)?> { null }

/**
 * The table of a section and the card of its current record. From 1200 wide the card stands next to [main], with
 * [empty] in it while nothing is shown; on [WideSize.Compact] it lies over [main] and only while something is shown.
 * On a phone there is [main] alone. Esc and «back» close the card. Each item gets a `ViewModelStoreOwner` of its own,
 * so `koinViewModel()` in [card] needs no key. [minCardWidth] widens the card for content that does not fit it yet.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun <T : Any> MtCardLayout(
    state: MtCardState<T>,
    main: @Composable () -> Unit,
    card: @Composable (T) -> Unit,
    empty: @Composable () -> Unit = {},
    minCardWidth: Dp = 0.dp,
    modifier: Modifier = Modifier,
) {
    val size = LocalWindowLayout.current.size
    val shown = state.shown
    val stores = LocalViewModelStoreOwner.current?.let { viewModel(key = "MtCardLayout") { DetailStores() } }
    // Cleared after the card of the item has left the composition, not during it.
    LaunchedEffect(stores, shown) { stores?.retainOnly(shown) }
    // Composed when the card opens, so it is newer than the handlers of what was there before and older than those
    // inside the card.
    if (size != null && shown != null) {
        NavigationBackHandler(
            state = rememberNavigationEventState(NavigationEventInfo.None),
            onBackCompleted = state::close,
        )
    }
    val mainFocus = remember { FocusRequester() }
    val focus = remember { CardFocus() }
    LaunchedEffect(shown == null) {
        if (shown == null && focus.inCard) {
            focus.inCard = false
            // A frame for the card to leave.
            withFrameNanos {}
            if (!focus.savedInMain || !mainFocus.restoreFocusedChild()) {
                // Nothing to give it back to: the container itself, never the first field of the table's screen.
                focus.containerTakes = true
                mainFocus.requestFocus()
            }
            focus.savedInMain = false
        }
    }
    val beside = size != null && !size.cardOverlays
    val width = if (size == null) 0.dp else max(size.cardWidth, minCardWidth)
    Box(modifier.fillMaxSize()) {
        // One place of the table in every layout: crossing a width keeps its scroll and saved state.
        Box(
            Modifier
                .fillMaxSize()
                .padding(end = if (beside) width else 0.dp)
                .onFocusChanged {
                    if (it.hasFocus) focus.inCard = false
                    if (!it.isFocused) focus.containerTakes = false
                }
                .focusRequester(mainFocus)
                // A focus group that can also hold the focus itself, only when put there by the code above.
                .focusProperties {
                    canFocus = focus.containerTakes
                    onExit = { focus.savedInMain = mainFocus.saveFocusedChild() }
                }
                .focusTarget(),
            propagateMinConstraints = true,
        ) { main() }
        if (size != null && (shown != null || beside)) {
            val colors = MonetaTheme.colors
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .width(width)
                    .then(if (beside) Modifier else Modifier.shadow(8.dp))
                    .background(colors.surfaceContainerLow)
                    // A click on an empty spot of the card must not reach the table under it.
                    .pointerInput(Unit) { detectTapGestures() }
                    .onFocusChanged { if (it.hasFocus) focus.inCard = true },
            ) {
                when {
                    shown == null -> empty()
                    else -> key(shown) {
                        CompositionLocalProvider(LocalCardClose provides state::close) {
                            if (stores == null) {
                                card(shown)
                            } else {
                                CompositionLocalProvider(LocalViewModelStoreOwner provides stores.ownerFor(shown)) { card(shown) }
                            }
                        }
                    }
                }
                VerticalDivider(color = colors.surfaceContainerHighest)
            }
        }
    }
}

private class CardFocus {
    var inCard = false
    var savedInMain = false
    var containerTakes = false
}

/** Title of a card: [actions] and «×» at its right. */
@Composable
fun MtCardHeader(
    title: String,
    onClose: () -> Unit,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = MonetaTheme.colors
    Row(
        modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                withCurrencyGlyphs(title),
                style = MonetaTheme.typography.titleMedium.copy(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    withCurrencyGlyphs(subtitle),
                    style = MonetaTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        actions()
        WideIconButton("close", "Закрыть", onClose)
    }
}

/** «⋮» with the rare actions of a card. */
@Composable
fun MtMoreButton(items: List<FabMenuItem>, modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    MoreButton(items, expanded, { expanded = it }, modifier)
}

@Composable
internal fun MoreButton(items: List<FabMenuItem>, expanded: Boolean, onExpandedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    var anchor by remember { mutableStateOf(Rect.Zero) }
    WideIconButton("more_vert", "Ещё действия", { onExpandedChange(!expanded) }, modifier.menuAnchor { anchor = it })
    if (expanded) MtAnchoredMenu(anchor, items.asMenu(), { onExpandedChange(false) })
}

internal fun List<FabMenuItem>.asMenu(): List<MtMenuEntry> =
    map { MtMenuEntry.Item(it.text, icon = it.icon, danger = it.danger, onClick = it.onClick) }

/**
 * «×» of a card with a header of its own (made before the card layout). Shown only on [WideSize.Compact], where the
 * card covers the table; elsewhere and outside a card — nothing.
 */
@Composable
fun MtCardCloseButton(modifier: Modifier = Modifier) {
    val close = LocalCardClose.current ?: return
    if (LocalWindowLayout.current.size != WideSize.Compact) return
    WideIconButton("close", "Закрыть", close, modifier)
}
