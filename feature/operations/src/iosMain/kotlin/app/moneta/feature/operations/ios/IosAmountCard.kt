package app.moneta.feature.operations.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.component.AmountFieldKind
import app.moneta.core.designsystem.ios.FittedText
import app.moneta.core.designsystem.ios.IosMetrics
import app.moneta.core.designsystem.ios.IosText
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.designsystem.ios.tabular
import app.moneta.feature.operations.entry.AmountFieldUi
import app.moneta.feature.operations.entry.BalanceUi
import app.moneta.feature.operations.entry.EntryUiState
import app.moneta.feature.operations.entry.EntryViewModel
import app.moneta.feature.operations.entry.logic.AmountSlot
import platform.Foundation.NSUserDefaults

/**
 * Probe: which keyboard and layout the entry has. Chosen by the argument of the launch: `-entryKeyboard native` or
 * `-entryKeyboard compact`; without it the entry is as it was.
 */
enum class IosEntryLook {
    Current,
    Native,
    Compact,
    ;

    internal companion object {
        fun chosen(): IosEntryLook = when (NSUserDefaults.standardUserDefaults.stringForKey("entryKeyboard")) {
            "native" -> Native
            "compact" -> Compact
            else -> Current
        }
    }
}

private const val LARGE = 46f
private const val SMALL = 32f

/** The amounts as on Android: a card each, the text on the left, the currency on the right, the balance and the envelope around. */
@Composable
internal fun AmountCards(state: EntryUiState.Ready, model: EntryViewModel, input: AmountInputs?) {
    val foreign = state.foreign
    val first = foreign?.original ?: state.from
    val second = foreign?.account ?: state.to
    Column(
        Modifier.fillMaxWidth().padding(horizontal = IosMetrics.Margin).padding(top = 12.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AmountCard(first, AmountSlot.From, state, model, input, if (second == null) LARGE else SMALL) {
            if (state.currencyChip != null) CurrencyMenu(state, model) else Currency(first)
        }
        if (second != null) AmountCard(second, AmountSlot.To, state, model, input, SMALL) { Currency(second) }
        foreign?.source?.let { SourceLine(it.text, it.resetText != null, model::resetAccountAmount) }
        state.rateText?.let { Line(it, IosTheme.type.footnote) }
    }
}

@Composable
private fun Currency(field: AmountFieldUi) = IosText(field.currency, IosTheme.type.subheadline.copy(fontWeight = FontWeight.Medium), IosTheme.colors.secondary, maxLines = 1)

@Composable
private fun AmountCard(
    field: AmountFieldUi,
    slot: AmountSlot,
    state: EntryUiState.Ready,
    model: EntryViewModel,
    input: AmountInputs?,
    size: Float,
    currency: @Composable () -> Unit,
) {
    val colors = IosTheme.colors
    val small = IosTheme.type.subheadline.tabular()
    val color = when {
        field.value.isEmpty() || field.value == "0" -> colors.tertiary
        field.kind == AmountFieldKind.Income -> colors.income
        else -> colors.label
    }
    val focused = state.keypadVisible && state.focused == slot
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(colors.cell).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        // Only a balance: the other words of this place explain the form.
        val balance = field.labelEnd?.takeIf { it.startsWith(BALANCE) }?.let { BalanceUi(it, field.labelEndNegative) }
            ?: if (slot == AmountSlot.From) state.fromBalance else state.toBalance
        Ends(field.label, balance?.text, balance?.negative == true, small)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).height((size * 1.2f).dp), contentAlignment = Alignment.CenterStart) {
                if (input != null) input.Field(field, slot, focused, size, color) else DrawnAmount(field, slot, focused, size, color, model)
            }
            currency()
        }
        val sum = typedAmount(field.value, field.code).sum
        when {
            sum != null -> IosText(sum, small.copy(fontWeight = FontWeight.SemiBold), colors.label, maxLines = 1)
            field.hint != null -> IosText(field.hint, small, colors.secondary)
            slot == AmountSlot.From && state.futureNote != null -> IosText("${state.dateChip}: будет ждать «Провести»", small, colors.orange)
            else -> field.envelope?.let { Ends(it.label, it.amount, it.negative, small, bothRed = true) }
        }
    }
}

@Composable
private fun Ends(start: String, end: String?, negative: Boolean, style: TextStyle, bothRed: Boolean = false) {
    val colors = IosTheme.colors
    val color = if (negative) colors.red else colors.secondary
    val spoken = spokenAmount(listOfNotNull(start, end).joinToString(", "))
    Row(Modifier.clearAndSetSemantics { contentDescription = spoken }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        IosText(start, style, if (bothRed) color else colors.secondary, Modifier.weight(1f), maxLines = 1)
        if (end != null) FittedText(end, style, color)
    }
}

/** The amount of our own keypad: the caret stands where the next digit goes, a tap moves it. */
@Composable
private fun DrawnAmount(field: AmountFieldUi, slot: AmountSlot, focused: Boolean, size: Float, color: Color, model: EntryViewModel) {
    val focus = LocalFocusManager.current
    val value = field.value.ifEmpty { "0" }
    val tint = IosTheme.colors.tint
    val shown = blinking(focused, "$value|${field.caret}")
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val current by rememberUpdatedState(value)
    val place = { position: Int ->
        focus.clearFocus()
        model.placeCaret(slot, current, position)
    }
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .pointerInput(slot) { detectTapGestures { at -> layout?.let { place(it.getOffsetForPosition(Offset(at.x, it.size.height / 2f))) } } }
            .clearAndSetSemantics {
                contentDescription = "${field.label}, ${spokenAmount("$value ${field.currency}")}"
                role = Role.Button
                onClick { place(value.length); true }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        BasicText(
            value,
            // The room of the caret after the last digit.
            Modifier.padding(end = 4.dp).drawWithContent {
                drawContent()
                val measured = layout ?: return@drawWithContent
                if (!shown) return@drawWithContent
                val x = measured.getHorizontalPosition((field.caret ?: value.length).coerceIn(0, measured.layoutInput.text.length), true)
                val height = measured.size.height * 0.78f
                drawRect(tint, Offset(x + 0.5.dp.toPx(), (this.size.height - height) / 2), Size(2.dp.toPx(), height))
            },
            style = TextStyle(fontWeight = FontWeight.Bold, lineHeight = (size * 1.13f).sp, color = color).tabular(),
            onTextLayout = { layout = it },
            maxLines = 1,
            softWrap = false,
            autoSize = TextAutoSize.StepBased(minFontSize = 17.sp, maxFontSize = size.sp, stepSize = 1.sp),
        )
    }
}
