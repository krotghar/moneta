package app.moneta.core.designsystem.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private const val BLINK_MILLIS = 500L

/** The least part of its size a sum is shown with. */
private const val SMALLEST = 0.6f

/** A sum that says the most on the screen: as large as [least], or as the text around it if that is larger; it gets smaller only when the width does not take it. */
@Composable
fun BigAmount(text: String, color: Color, modifier: Modifier = Modifier, least: Float = 34f, symbol: String? = null) {
    val size = maxOf(least, IosTheme.type.body.fontSize.value)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
        if (symbol != null) SfSymbol(symbol, size * 0.62f, color)
        BasicText(
            text,
            Modifier.weight(1f, fill = false),
            style = TextStyle(fontWeight = FontWeight.Bold, letterSpacing = 0.2.sp, lineHeight = (size * 1.2f).sp, color = color).tabular(),
            maxLines = 1,
            softWrap = false,
            autoSize = TextAutoSize.StepBased(minFontSize = minOf(17f, size * SMALLEST).sp, maxFontSize = size.sp, stepSize = 0.5.sp),
        )
    }
}

/** The amount typed on the keypad, in the middle, with a caret. [spoken] — what VoiceOver reads. */
@Composable
fun TypedAmountLine(text: String, empty: Boolean, spoken: String, modifier: Modifier = Modifier, least: Float = 46f) {
    val size = maxOf(least, IosTheme.type.body.fontSize.value)
    val colors = IosTheme.colors
    var caret by remember { mutableStateOf(true) }
    // The caret is solid while something is typed.
    LaunchedEffect(text) {
        caret = true
        while (true) {
            delay(BLINK_MILLIS)
            caret = !caret
        }
    }
    Row(
        modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken },
        horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BigAmount(text, if (empty) colors.tertiary else colors.label, Modifier.weight(1f, fill = false), size)
        Box(Modifier.size(2.dp, (size * 0.82f).dp).background(if (caret) colors.tint else Color.Transparent))
    }
}

/** A quick amount under the typed one, or a quick action over a list. */
@Composable
fun QuickChip(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, filled: Boolean = false) {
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
        ) { IosText(text, IosTheme.type.subheadline.tabular(), if (enabled) colors.label else colors.tertiary) }
    }
}

/** How much is left, [part] of one; not read by VoiceOver, the row says it in words. */
@Composable
fun LevelBar(part: Float, over: Boolean, modifier: Modifier = Modifier) {
    val colors = IosTheme.colors
    Box(modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(colors.fill)) {
        Box(Modifier.fillMaxWidth(if (over) 1f else part.coerceIn(0f, 1f)).fillMaxHeight().background(if (over) colors.red else colors.tint))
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

/** The five largest sizes of the system: a row has no room for anything beside its text. */
val IosType.accessibility: Boolean get() = body.fontSize.value > ACCESSIBILITY_FROM

private const val ACCESSIBILITY_FROM = 24f

/** [IosText] that never breaks a word: the text gets smaller until its longest word fits. */
@Composable
fun WholeWords(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    val words = remember(text) { text.split(' ', '-', '\n') }
    // The usual words fit any row at the usual sizes: nothing to measure.
    if (!IosTheme.type.large && words.all { it.length < LONG_WORD }) return IosText(text, style, color, modifier)
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier, propagateMinConstraints = true) {
        val widest = remember(words, style) { words.maxOf { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width } }
        val scale = if (widest > constraints.maxWidth) constraints.maxWidth * FITTED / widest else 1f
        IosText(text, style.copy(fontSize = style.fontSize * scale, lineHeight = style.lineHeight * scale), color)
    }
}

private const val LONG_WORD = 10

/** The widths of glyphs do not shrink exactly with the size. */
private const val FITTED = 0.98f
