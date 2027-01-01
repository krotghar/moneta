package app.moneta.core.designsystem.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** The size of a typed amount: never smaller than the text around it, whatever its size. */
fun IosType.amountSize(size: Float): Float = maxOf(size, body.fontSize.value * 1.1f)

/** The card of an amount typed on the keypad. [outlined] — the one of two the keys go to; [onTap] — the whole card takes the keypad. */
@Composable
fun IosAmountCard(
    vertical: Dp,
    modifier: Modifier = Modifier,
    outlined: Boolean = false,
    onTap: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = IosTheme.colors
    val shape = RoundedCornerShape(IosMetrics.Corner)
    val tap by rememberUpdatedState(onTap)
    val taps = if (onTap == null) Modifier else Modifier.pointerInput(Unit) { detectTapGestures { tap?.invoke() } }
    val outline = if (outlined) Modifier.border(2.dp, colors.tint, shape) else Modifier
    Column(
        modifier.fillMaxWidth().clip(shape).background(colors.cell).then(outline).then(taps).padding(horizontal = 16.dp, vertical = vertical),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        content = content,
    )
}

/** The number and the currency after it; [size] is what [amountSize] gives. */
@Composable
fun IosAmountRow(size: Float, currency: @Composable () -> Unit, number: @Composable () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).height((size * 1.2f).dp), contentAlignment = Alignment.CenterStart) { number() }
        currency()
    }
}

/**
 * The amount typed on the keypad: [caret] stands where the next digit goes. With [onPlace] a tap on the number moves it:
 * the text the tap was on and the place in it.
 */
@Composable
fun IosAmountNumber(
    value: String,
    caret: Int,
    focused: Boolean,
    size: Float,
    color: Color,
    spoken: String,
    onPlace: ((String, Int) -> Unit)? = null,
) {
    val tint = IosTheme.colors.tint
    val shown = blinking(focused, "$value|$caret")
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val current by rememberUpdatedState(value)
    val placed by rememberUpdatedState(onPlace)
    val place = { position: Int -> placed?.invoke(current, position) }
    val touch = if (onPlace == null) {
        Modifier.clearAndSetSemantics { contentDescription = spoken }
    } else {
        Modifier
            .pointerInput(Unit) { detectTapGestures { at -> layout?.let { place(it.getOffsetForPosition(Offset(at.x, it.size.height / 2f))) } } }
            .clearAndSetSemantics {
                contentDescription = spoken
                role = Role.Button
                onClick { place(value.length); true }
            }
    }
    Box(Modifier.fillMaxWidth().heightIn(min = 44.dp).then(touch), contentAlignment = Alignment.CenterStart) {
        BasicText(
            value,
            // The room of the caret after the last digit.
            Modifier.padding(end = 4.dp).drawWithContent {
                drawContent()
                val measured = layout ?: return@drawWithContent
                if (!shown) return@drawWithContent
                val x = measured.getHorizontalPosition(caret.coerceIn(0, measured.layoutInput.text.length), true)
                val height = measured.size.height * 0.78f
                drawRect(tint, Offset(x + 0.5.dp.toPx(), (this.size.height - height) / 2), Size(2.dp.toPx(), height))
            },
            style = TextStyle(fontWeight = FontWeight.Bold, lineHeight = (size * 1.13f).sp, color = color).tabular(),
            onTextLayout = { layout = it },
            maxLines = 1,
            softWrap = false,
            autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = size.sp, stepSize = 1.sp),
        )
    }
}

@Composable
private fun blinking(on: Boolean, value: String): Boolean {
    var shown by remember { mutableStateOf(true) }
    // The caret is solid while something is typed.
    LaunchedEffect(on, value) {
        shown = true
        while (on) {
            delay(500)
            shown = !shown
        }
    }
    return on && shown
}

/** The two ends of a line of the card: a label and what stands against it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IosEnds(
    start: String,
    end: String?,
    negative: Boolean,
    startStyle: TextStyle,
    endStyle: TextStyle,
    color: Color,
    /** Money on both sides: nothing is cut, the pair stands in two lines. */
    wraps: Boolean = false,
    /** [start] is a name: it is cut, so the card keeps its height. */
    cuts: Boolean = false,
) {
    val endColor = if (negative) IosTheme.colors.red else IosTheme.colors.secondary
    val spoken = spokenAmount(listOfNotNull(start.ifEmpty { null }, end).joinToString(", "))
    val said = Modifier.clearAndSetSemantics { contentDescription = spoken }
    if (IosTheme.type.large) {
        Column(said) {
            if (start.isNotEmpty()) IosText(start, startStyle, color)
            if (end != null) FittedText(end, endStyle, endColor)
        }
    } else if (wraps) {
        FlowRow(said.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IosText(start, startStyle, color)
            if (end != null) BasicText(end, Modifier.weight(1f).width(IntrinsicSize.Max), endStyle.copy(color = endColor, textAlign = TextAlign.End), maxLines = 1, softWrap = false)
        }
    } else {
        Row(said, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (cuts) IosText(start, startStyle, color, Modifier.weight(1f), maxLines = 1) else FittedText(start, startStyle, color, Modifier.weight(1f))
            if (end != null) FittedText(end, endStyle, endColor)
        }
    }
}
