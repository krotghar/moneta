package app.moneta.core.designsystem.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.icon.MtIcon
import kotlinx.coroutines.delay

private const val BLINK_MILLIS = 500L

private val CaretGap = 2.dp
private val CaretWidth = 2.dp

/** The height of the caret, in the sizes of the text. */
private const val CARET_PART = 0.82f

/** The least part of its size a sum is shown with. */
private const val SMALLEST = 0.6f

/** A sum that says the most on the screen: as large as [least], or as the text around it if that is larger; it gets smaller only when the width does not take it. */
@Composable
fun BigAmount(text: String, color: Color, modifier: Modifier = Modifier, least: Float = 34f, symbol: String? = null, onLayout: ((TextLayoutResult) -> Unit)? = null) {
    val size = maxOf(least, IosTheme.type.body.fontSize.value)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
        if (symbol != null) MtIcon(symbol, size = (size * 0.8f).dp, tint = color)
        BasicText(
            text,
            Modifier.weight(1f, fill = false),
            style = TextStyle(fontWeight = FontWeight.Bold, letterSpacing = 0.2.sp, lineHeight = (size * 1.2f).sp, color = color).tabular(),
            onTextLayout = onLayout,
            maxLines = 1,
            softWrap = false,
            autoSize = TextAutoSize.StepBased(minFontSize = minOf(17f, size * SMALLEST).sp, maxFontSize = size.sp, stepSize = 0.5.sp),
        )
    }
}

/** The amount typed on the keypad, in the middle: the caret stands after [value], the currency after the caret. [spoken] — what VoiceOver reads. */
@Composable
fun TypedAmountLine(value: String, symbol: String?, empty: Boolean, spoken: String, modifier: Modifier = Modifier, least: Float = 46f) {
    val size = maxOf(least, IosTheme.type.body.fontSize.value)
    val colors = IosTheme.colors
    var caret by remember { mutableStateOf(true) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    // The caret is solid while something is typed.
    LaunchedEffect(value) {
        caret = true
        while (true) {
            delay(BLINK_MILLIS)
            caret = !caret
        }
    }
    Box(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken }, contentAlignment = Alignment.Center) {
        BigAmount(
            if (symbol == null) value else "$value\u00A0$symbol",
            if (empty) colors.tertiary else colors.label,
            // The caret does not go past the edge of a sum without a currency.
            Modifier.padding(horizontal = CaretGap + CaretWidth).drawWithContent {
                drawContent()
                val text = layout ?: return@drawWithContent
                if (!caret) return@drawWithContent
                val height = text.layoutInput.style.fontSize.toPx() * CARET_PART
                val x = text.getHorizontalPosition(value.length.coerceAtMost(text.layoutInput.text.length), true) + CaretGap.toPx()
                drawRect(colors.tint, Offset(x, (this.size.height - height) / 2), Size(CaretWidth.toPx(), height))
            },
            size,
            onLayout = { layout = it },
        )
    }
}

/** A quick amount under the typed one, or a quick action over a list; [symbol] — a sign before the words. */
@Composable
fun QuickChip(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, filled: Boolean = false, symbol: String? = null) {
    val colors = IosTheme.colors
    val height = if (IosTheme.type.large) 44.dp else 36.dp
    Box(
        modifier
            .clickable(interactionSource = null, indication = null, enabled = enabled, onClick = onClick)
            .defaultMinSize(minHeight = 44.dp)
            .clearAndSetSemantics {
                contentDescription = text
                role = Role.Button
                if (enabled) onClick { onClick(); true } else disabled()
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            // Half of the least height: a chip of two lines keeps the corners of one.
            Modifier.clip(RoundedCornerShape(height / 2)).background(if (filled) colors.fill else colors.cell).heightIn(min = height).padding(horizontal = 13.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (symbol != null) MtIcon(symbol, size = 16.dp, tint = colors.secondary)
                IosText(text, IosTheme.type.subheadline.tabular(), if (enabled) colors.label else colors.tertiary)
            }
        }
    }
}

/** What the bars take of the screen: it changes after the first layout too, when a bar comes over the list. */
val ScrollLink.bars: Float get() = topInset + bottomInset

/**
 * Moves the list of [LinkedList] so that the item at [index] is seen whole, [margin] points away from the bars; does nothing
 * when it is. [fromTop] — nobody has scrolled the list yet: it stands at its top if the item is seen there. The heights of the
 * rows above may be estimates, so the place is right to a row.
 */
fun ScrollLink.reveal(index: Int, state: LazyListState, density: Density, fromTop: Boolean = false, margin: Float = 8f) {
    if (index !in 0 until heights.size) return
    val viewport = state.layoutInfo.viewportSize.height / density.density
    if (viewport <= 0f) return
    val top = heights.top(index).toFloat()
    val bottom = top + heights.height(index)
    val room = viewport - bars
    val now = if (fromTop) 0f else offset
    val target = when {
        top - margin < now -> top - margin
        bottom + margin > now + room -> bottom + margin - room
        else -> now
    }
    val end = (heights.total - room).coerceAtLeast(0.0).toFloat()
    val place = target.coerceIn(0f, end)
    if (place != offset) onScrollRequest(place.toDouble(), !fromTop)
}

/** Whether the items from [from] to [to] fit together in what the bars leave of the list. */
fun ScrollLink.holds(state: LazyListState, density: Density, from: Int, to: Int): Boolean {
    if (from < 0 || to !in from until heights.size) return false
    val viewport = state.layoutInfo.viewportSize.height / density.density
    return heights.top(to + 1) - heights.top(from) <= viewport - bars
}

/** See [HeightIndex.fit]; the room is what the bars leave of the list. */
fun ScrollLink.fit(
    state: LazyListState,
    density: Density,
    last: Int,
    grown: Float,
    spread: Float,
    maxGrow: Float,
    maxSpread: Float,
    grows: (Int) -> Boolean,
    spreads: (Int) -> Boolean,
    free: (Int) -> Boolean,
): EdgeFit? {
    val viewport = state.layoutInfo.viewportSize.height / density.density
    if (viewport <= 0f || last !in 0 until heights.size) return null
    return heights.fit(viewport - bars, last, grown, spread, maxGrow, maxSpread, grows, spreads, free)
}

/** Moves the list to where the keypad cuts no item, see [HeightIndex.rest]; [fromTop] — from its top, without a move to see. */
fun ScrollLink.rest(state: LazyListState, density: Density, focused: Int, last: Int, fromTop: Boolean, free: (Int) -> Boolean) {
    val viewport = state.layoutInfo.viewportSize.height / density.density
    if (viewport <= 0f || last !in 0 until heights.size) return
    val place = heights.rest(viewport - bars, focused, last, if (fromTop) 0f else offset, free) ?: return
    if (place != offset) onScrollRequest(place.toDouble(), !fromTop)
}

/** The five largest sizes of the system: a row has no room for anything beside its text. */
val IosType.accessibility: Boolean get() = huge

/** [IosText] that never breaks a word at any size of the text, see [WordFit]. */
@Composable
fun WholeWords(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier) = IosText(text, style, color, modifier, keepsWords = true)
