package app.moneta.core.designsystem.component

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.CATEGORY_CIRCLE_ALPHA
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import kotlin.math.roundToInt

/** A line of [MtAnchoredMenu]. */
@Immutable
sealed interface MtMenuEntry {
    /**
     * [keywords] — what else the search looks at (the group of a category). [trailing] — the text at the right (what is
     * left in the envelope), red with [trailingError]. [avatar] — draws [icon] in a circle of this colour.
     * [selected] — the current choice, marked by a check. [indented] — an item of the group whose header stands above.
     * [heads] — a group that can be chosen itself: bold, it stays above its indented items that a search has left.
     * [alias] — the name the search ranks the item by when [text] does not say which it is.
     */
    class Item(
        val text: String,
        val icon: String? = null,
        val trailing: String? = null,
        val keywords: String = "",
        val danger: Boolean = false,
        val enabled: Boolean = true,
        val selected: Boolean = false,
        val trailingError: Boolean = false,
        val avatar: Color? = null,
        val indented: Boolean = false,
        val heads: Boolean = false,
        val alias: String? = null,
        val onClick: () -> Unit,
    ) : MtMenuEntry

    /** [group] — the name of a group: it stays above its indented items that a search has left. */
    class Header(val text: String, val group: Boolean = false) : MtMenuEntry

    data object Divider : MtMenuEntry
}

/** The bounds of the button that opens a menu, in window coordinates, as [MtAnchoredMenu] wants them. */
fun Modifier.menuAnchor(onBounds: (Rect) -> Unit): Modifier = onGloballyPositioned { onBounds(it.boundsInWindow()) }

/** With a [query] only the items that match it are left, without dividers and headers other than those of groups. */
internal fun menuEntries(entries: List<MtMenuEntry>, query: String): List<MtMenuEntry> {
    val asked = query.trim()
    if (asked.isEmpty()) return entries
    return buildList {
        var group: MtMenuEntry? = null
        entries.forEach { entry ->
            when (entry) {
                is MtMenuEntry.Header -> group = entry.takeIf { it.group }
                MtMenuEntry.Divider -> group = null
                is MtMenuEntry.Item -> {
                    if (!entry.indented) group = entry.takeIf { it.heads }
                    if ("${entry.text} ${entry.keywords}".contains(asked, ignoreCase = true)) {
                        group?.takeIf { it !== entry }?.let(::add)
                        group = null
                        add(entry)
                    }
                }
            }
        }
    }
}

/**
 * The item Enter takes for [query]: the one named exactly so, alone or before a comma («Еда, без подкатегории»),
 * then the first whose text starts with it, then one with a word that does, then one that contains it, and only then one found by its keywords, as every category of a group is by the name of the group.
 */
internal fun menuBest(items: List<MtMenuEntry.Item>, query: String): Int {
    val asked = query.trim()
    if (asked.isEmpty() || items.isEmpty()) return 0
    return items.indices.minBy { index ->
        val text = items[index].alias ?: items[index].text
        when {
            text.equals(asked, ignoreCase = true) -> -2
            text.startsWith("$asked,", ignoreCase = true) -> -1
            text.startsWith(asked, ignoreCase = true) -> 0
            text.indices.any { (it == 0 || !text[it - 1].isLetterOrDigit()) && text.startsWith(asked, it, ignoreCase = true) } -> 1
            text.contains(asked, ignoreCase = true) -> 2
            // Only stands over what was found.
            items[index].heads -> 4
            else -> 3
        }
    }
}

/** The cursor among [count] items after [delta] steps; from nothing (−1) either arrow enters at its end. */
internal fun menuStep(cursor: Int, delta: Int, count: Int): Int = when {
    count == 0 -> -1
    cursor < 0 -> if (delta > 0) 0 else count - 1
    else -> (cursor + delta).coerceIn(0, count - 1)
}

/**
 * The height a menu may take: [limit], but no more than the roomier side of the anchor has above the [keyboard]. With
 * the keyboard open and less than [least] on both sides, the menu takes what is above the keyboard, over its anchor.
 */
internal fun menuMaxHeight(anchor: IntRect, windowHeight: Int, gap: Int, margin: Int, limit: Int, keyboard: Int = 0, least: Int = 0): Int {
    val floor = windowHeight - keyboard
    val below = floor - margin - anchor.bottom - gap
    val above = minOf(anchor.top - gap, floor - margin) - margin
    val beside = maxOf(below, above, 0)
    val room = if (keyboard > 0 && beside < least) maxOf(floor - 2 * margin, 0) else beside
    return minOf(limit, room)
}

internal data class MenuPlace(val offset: IntOffset, val above: Boolean)

/**
 * Under the anchor, above it when it does not fit below, never outside the window or under the [keyboard] at its
 * bottom. [keep] — the side chosen before: a menu shortened by its search must not jump to the other side.
 */
internal fun menuPlace(
    anchor: IntRect,
    window: IntSize,
    content: IntSize,
    gap: Int,
    margin: Int,
    keep: Boolean?,
    keyboard: Int = 0,
): MenuPlace {
    val floor = window.height - keyboard
    val below = floor - margin - anchor.bottom - gap
    val over = minOf(anchor.top - gap, floor - margin) - margin
    val above = keep ?: (content.height > below && over > below)
    val y = if (above) anchor.top - gap - content.height else anchor.bottom + gap
    val x = anchor.left.coerceAtMost(window.width - margin - content.width).coerceAtLeast(margin)
    return MenuPlace(IntOffset(x, y.coerceAtMost(floor - margin - content.height).coerceAtLeast(margin)), above)
}

private val MenuLimit = 420.dp
private val MenuLeastOverKeyboard = 240.dp
private val MenuGap = 4.dp
private val MenuMargin = 8.dp

/**
 * The menu of the wide layout, at the place of the click: under [anchor] (window coordinates) or above it, up to 420
 * high and clear of the on-screen keyboard. With [searchHint] a search field that takes what is typed at once. Arrows and Enter choose, Esc, «back» and a
 * click outside close; [onDismiss] comes before the item's `onClick` too.
 */
@Composable
fun MtAnchoredMenu(
    anchor: Rect,
    entries: List<MtMenuEntry>,
    onDismiss: () -> Unit,
    searchHint: String? = null,
    width: Dp = 240.dp,
) {
    // A menu opened again right after a choice, with no frame between, is a new one: without the query of the last.
    var opening by remember { mutableIntStateOf(0) }
    val dismiss = {
        opening++
        onDismiss()
    }
    key(opening) { AnchoredMenu(anchor, entries, dismiss, searchHint, width) }
}

@Composable
private fun AnchoredMenu(anchor: Rect, entries: List<MtMenuEntry>, onDismiss: () -> Unit, searchHint: String?, width: Dp) {
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    val gap = with(density) { MenuGap.roundToPx() }
    val margin = with(density) { MenuMargin.roundToPx() }
    val bounds = IntRect(anchor.left.roundToInt(), anchor.top.roundToInt(), anchor.right.roundToInt(), anchor.bottom.roundToInt())
    // Read out here: on Android the popup is a window of its own, without the insets of the app's one.
    val keyboard = WindowInsets.ime.getBottom(density)
    val maxHeight = with(density) {
        menuMaxHeight(bounds, window.height, gap, margin, MenuLimit.roundToPx(), keyboard, MenuLeastOverKeyboard.roundToPx()).toDp()
    }
    val maxWidth = with(density) { (window.width - 2 * margin).toDp() }
    var origin by remember { mutableStateOf<Offset?>(null) }
    val side = remember(anchor, keyboard) { mutableStateOf<Boolean?>(null) }
    val position = remember(bounds, origin, keyboard) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                // The popup may count from another origin than the window (Android): the parent's place in both
                // systems gives the difference.
                val at = origin
                val shift = if (at == null) {
                    IntOffset.Zero
                } else {
                    IntOffset(anchorBounds.left - at.x.roundToInt(), anchorBounds.top - at.y.roundToInt())
                }
                // The popup's window may have the keyboard taken off already: only what still overlaps it counts.
                val covered = if (keyboard == 0) 0 else (windowSize.height - (window.height - keyboard + shift.y)).coerceAtLeast(0)
                val place = menuPlace(bounds.translate(shift), windowSize, popupContentSize, gap, margin, side.value, covered)
                side.value = place.above
                return place.offset
            }
        }
    }
    Box(Modifier.onGloballyPositioned { origin = it.positionInWindow() }) {
        Popup(popupPositionProvider = position, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
            MenuContent(entries, onDismiss, searchHint, Modifier.width(width.coerceAtMost(maxWidth)).heightIn(max = maxHeight))
        }
    }
}

/** What a menu knows between its compositions. */
private class MenuState {
    var closed = false

    /** `null` — the keys come through the focus. */
    var keys: KeyOwner? = null

    var place: LayoutCoordinates? = null

    /** The last event came with the pointer at another point of the window. When the rows move under it, one comes too. */
    var pointerMoved = false
        private set
    private var pointer: Offset? = null

    fun follow(position: Offset) {
        val at = place?.takeIf { it.isAttached }?.localToWindow(position) ?: return
        pointerMoved = pointer != null && at != pointer
        pointer = at
    }
}

private val HoverEvents = setOf(PointerEventType.Enter, PointerEventType.Move)

@Composable
private fun MenuContent(entries: List<MtMenuEntry>, onDismiss: () -> Unit, searchHint: String?, modifier: Modifier) {
    val colors = MonetaTheme.colors
    var query by remember { mutableStateOf(TextFieldValue()) }
    var cursor by remember { mutableIntStateOf(if (searchHint != null) 0 else -1) }
    val shown = remember(entries, query.text) { menuEntries(entries, query.text) }
    val items = shown.filterIsInstance<MtMenuEntry.Item>().filter { it.enabled }
    val rootFocus = remember { FocusRequester() }
    val fieldFocus = remember { FocusRequester() }
    var fieldFocused by remember { mutableStateOf(false) }
    var rootAsked by remember { mutableStateOf(false) }
    val touch = LocalTouchInput.current

    val latest by rememberUpdatedState(entries)
    val state = remember { MenuState() }

    /** By the query of this very moment: Enter may come before the next composition. */
    fun matching() = menuEntries(latest, query.text).filterIsInstance<MtMenuEntry.Item>().filter { it.enabled }

    fun search(next: TextFieldValue) {
        val changed = next.text != query.text
        query = next
        if (changed) cursor = menuBest(matching(), next.text)
    }
    /** Once: the menu goes away with the next frame only, and more keys may come before it. */
    fun close() {
        if (state.closed) return
        state.closed = true
        // Now, not when the menu has left the screen: what is pressed next is for what is under it.
        state.keys?.let(KeyOwners::remove)
        onDismiss()
    }
    fun choose(item: MtMenuEntry.Item) {
        if (state.closed) return
        close()
        item.onClick()
    }
    fun take(key: EarlyKey) {
        when (key) {
            is EarlyKey.Text -> if (searchHint != null) search(query.typed(key.text.inOneLine()))
            EarlyKey.Backspace -> search(query.erased())
            is EarlyKey.Edit -> search(query.edited(key))
            is EarlyKey.Enter -> matching().getOrNull(cursor)?.let(::choose)
            EarlyKey.Escape -> close()
            EarlyKey.Up -> cursor = menuStep(cursor, -1, matching().size)
            EarlyKey.Down -> cursor = menuStep(cursor, 1, matching().size)
            EarlyKey.Undo -> search(TextFieldValue())
            is EarlyKey.Tab -> Unit
        }
    }
    if (touch) {
        MtOrdinaryKeys()
    } else {
        DisposableEffect(Unit) {
            val keys = FieldKeys({ query }, ::take)
            state.keys = keys
            KeyOwners.push(keys)
            onDispose { KeyOwners.remove(keys) }
        }
    }
    // Under a finger the field waits for a tap: focus would raise the keyboard over half of the menu.
    LaunchedEffect(Unit) {
        if (searchHint != null && !touch) {
            withFrameNanos {}
            fieldFocus.requestFocus()
        }
    }
    Column(
        modifier
            .onGloballyPositioned { state.place = it }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) state.follow(awaitPointerEvent(PointerEventPass.Initial).changes.first().position)
                }
            }
            .shadow(8.dp, MtShapes.md)
            .clip(MtShapes.md)
            .background(colors.surfaceContainer)
            .border(1.dp, colors.outlineVariant, MtShapes.md)
            .onPreviewKeyEvent { event ->
                val down = event.type == KeyEventType.KeyDown
                when (event.key) {
                    // On the press: from the input of the web search field the release does not arrive, and «back»
                    // acts on the press too. Both are taken, so neither goes to what is under the menu.
                    Key.Escape -> {
                        if (down) take(EarlyKey.Escape)
                        true
                    }
                    Key.DirectionDown, Key.DirectionUp -> {
                        if (down) take(if (event.key == Key.DirectionDown) EarlyKey.Down else EarlyKey.Up)
                        true
                    }
                    Key.Enter, Key.NumPadEnter -> {
                        if (down) take(EarlyKey.Enter(shift = false))
                        true
                    }
                    else -> false
                }
            }
            // What is typed before the field has the focus.
            .onKeyEvent { event ->
                if (searchHint == null || fieldFocused || event.type != KeyEventType.KeyDown) return@onKeyEvent false
                val early = earlyKeyOf(event)
                if (early !is EarlyKey.Text && early != EarlyKey.Backspace) return@onKeyEvent false
                if (capturesPageKeys && !touch) return@onKeyEvent false
                take(early)
                true
            }
            // The focus must be inside the popup from its first frame, or the keys have nowhere to go.
            .onPlaced {
                if (!rootAsked) {
                    rootAsked = true
                    rootFocus.requestFocus()
                }
            }
            .focusRequester(rootFocus)
            .focusable()
            .padding(6.dp),
    ) {
        if (searchHint != null) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
                    .height(denseHeight(30.dp))
                    .clip(MtShapes.sm)
                    .background(colors.surfaceContainerLowest)
                    .border(if (fieldFocused) 2.dp else 1.dp, if (fieldFocused) colors.primary else colors.outlineVariant, MtShapes.sm)
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                val style = MonetaTheme.typography.bodyMedium
                if (query.text.isEmpty()) Text(searchHint, style = style, color = colors.onSurfaceVariant, maxLines = 1)
                val composed = query
                BasicTextField(
                    value = composed,
                    onValueChange = { search(changeOf(query, composed, it)) },
                    singleLine = true,
                    textStyle = style.copy(color = colors.onSurface),
                    cursorBrush = SolidColor(colors.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(fieldFocus)
                        .onFocusChanged { fieldFocused = it.isFocused }
                        .semantics { contentDescription = searchHint },
                )
            }
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            shown.forEach { entry ->
                when (entry) {
                    MtMenuEntry.Divider -> Box(Modifier.padding(vertical = 5.dp).fillMaxWidth().height(1.dp).background(colors.outlineVariant))
                    is MtMenuEntry.Header -> MenuNote(entry.text, strong = entry.group)
                    is MtMenuEntry.Item -> {
                        val index = items.indexOfFirst { it === entry }
                        MenuItem(entry, atCursor = index >= 0 && index == cursor, onHover = { if (index >= 0 && state.pointerMoved) cursor = index }) { choose(entry) }
                    }
                }
            }
            if (shown.isEmpty()) MenuNote("Ничего не нашлось")
        }
    }
}

@Composable
private fun MenuNote(text: String, strong: Boolean = false) {
    Text(
        text,
        Modifier.padding(start = 9.dp, end = 9.dp, top = 8.dp, bottom = 3.dp),
        style = if (strong) MonetaTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold) else MonetaTheme.typography.bodySmall,
        color = if (strong) MonetaTheme.colors.onSurface else MonetaTheme.colors.onSurfaceVariant,
    )
}

/** The icon of a category in the circle of its colour. */
@Composable
internal fun MenuSign(icon: String, color: Color) {
    Box(Modifier.size(22.dp).clip(CircleShape).background(color.copy(alpha = CATEGORY_CIRCLE_ALPHA)), contentAlignment = Alignment.Center) {
        MtIcon(icon, size = 14.dp, tint = color)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MenuItem(item: MtMenuEntry.Item, atCursor: Boolean, onHover: () -> Unit, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    val view = remember { BringIntoViewRequester() }
    val hover by rememberUpdatedState(onHover)
    LaunchedEffect(atCursor) { if (atCursor) view.bringIntoView() }
    val content = when {
        !item.enabled -> colors.onSurface.copy(alpha = 0.38f)
        item.danger -> colors.error
        atCursor -> colors.onSecondaryContainer
        else -> colors.onSurface
    }
    Row(
        Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(view)
            .heightIn(min = denseHeight(32.dp))
            .clip(RowShape)
            .background(if (atCursor) colors.secondaryContainer else Color.Transparent)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) if (awaitPointerEvent().type in HoverEvents) hover()
                }
            }
            // The arrows move the cursor, not the focus.
            .focusProperties { canFocus = false }
            .clickable(enabled = item.enabled, role = Role.Button, onClick = onClick)
            .semantics { if (item.selected) selected = true }
            .padding(start = if (item.indented) 25.dp else 9.dp, end = 9.dp, top = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (item.icon != null) {
            if (item.avatar != null) {
                MenuSign(item.icon, item.avatar)
            } else {
                MtIcon(item.icon, size = 20.dp, tint = content)
            }
        }
        Text(
            withCurrencyGlyphs(item.text),
            Modifier.weight(1f),
            style = MonetaTheme.typography.bodyMedium.copy(fontWeight = if (item.selected || item.heads) FontWeight.SemiBold else FontWeight.Normal),
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (item.trailing != null) {
            Text(
                withCurrencyGlyphs(item.trailing),
                style = MonetaTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum", fontSize = 13.sp),
                color = if (item.trailingError) colors.error else colors.onSurfaceVariant,
                maxLines = 1,
            )
        }
        if (item.selected) MtIcon("check", size = 18.dp, tint = content)
    }
}

private val RowShape = androidx.compose.foundation.shape.RoundedCornerShape(7.dp)
