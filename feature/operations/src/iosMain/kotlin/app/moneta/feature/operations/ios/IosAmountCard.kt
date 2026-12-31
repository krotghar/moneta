package app.moneta.feature.operations.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.component.AmountFieldKind
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.ios.FittedText
import app.moneta.core.designsystem.ios.IosMetrics
import app.moneta.core.designsystem.ios.IosText
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.MenuAnchor
import app.moneta.core.designsystem.ios.MenuChoice
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.designsystem.ios.tabular
import app.moneta.core.model.account.AccountId
import app.moneta.feature.operations.entry.AccountChipUi
import app.moneta.feature.operations.entry.AmountFieldUi
import app.moneta.feature.operations.entry.BalanceUi
import app.moneta.feature.operations.entry.EntryUiState
import app.moneta.feature.operations.entry.EntryViewModel
import app.moneta.feature.operations.entry.debt.DebtEntryUiState
import app.moneta.feature.operations.entry.debt.DebtFooter
import app.moneta.feature.operations.entry.logic.AmountSlot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private const val LARGE = 38f
private const val SMALL = 32f
private const val BALANCE = "баланс "

/**
 * The amounts as on Android: a card each, the text on the left, the currency on the right, the balance and the envelope around.
 * The accounts of a transfer between currencies are chosen in the cards, the rate is between them.
 */
@Composable
internal fun AmountCards(state: EntryUiState.Ready, model: EntryViewModel) {
    val foreign = state.foreign
    val first = foreign?.original ?: state.from
    val second = foreign?.account ?: state.to
    val typed = { slot: AmountSlot -> state.keypadVisible && state.focused == slot }
    CardsColumn {
        AmountCard(
            first,
            typed(AmountSlot.From),
            if (second == null) LARGE else SMALL,
            first.balance(),
            { value, at -> model.placeCaret(AmountSlot.From, value, at) },
            account = if (state.isFx) AccountMenu(state.fromAccountName, state.fromAccounts, model::selectAccount) else null,
        ) { if (state.currencyChip != null) CurrencyMenu(state, model) else Currency(first) }
        foreign?.source?.let { SourceLine(it.text, it.resetText != null, model::resetAccountAmount) }
        if (state.isFx) RateRow(state.rateText.orEmpty(), model::swapAccounts)
        if (second != null) {
            AmountCard(
                second,
                typed(AmountSlot.To),
                SMALL,
                second.balance(),
                { value, at -> model.placeCaret(AmountSlot.To, value, at) },
                under = state.dayHint,
                account = if (state.isFx) AccountMenu(state.toAccountName, state.toAccounts, model::selectToAccount) else null,
            ) { Currency(second) }
        }
    }
}

/** The amount of a debt; under it — what the debt becomes. */
@Composable
internal fun DebtAmountCard(state: DebtEntryUiState.Ready, onPlace: (String, Int) -> Unit) = CardsColumn {
    // The card does not change its height when the line comes.
    val footer = state.footer ?: DebtFooter("\u00A0")
    AmountCard(state.amount, state.keypadVisible, LARGE, state.amount.balance(), onPlace, footer = footer) { Currency(state.amount) }
    state.otherCurrencyNote?.let { Line(it, IosTheme.type.footnote) }
}

@Composable
internal fun CardsColumn(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().padding(horizontal = IosMetrics.Margin).padding(top = formGap, bottom = formGap - ChipRoom),
    verticalArrangement = Arrangement.spacedBy(formGap),
    horizontalAlignment = Alignment.CenterHorizontally,
    content = content,
)

/** The rate of a transfer between currencies and the button that swaps its accounts. */
@Composable
private fun RateRow(text: String, onSwap: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(44.dp)
                .clickable(interactionSource = null, indication = null, onClick = onSwap)
                .clearAndSetSemantics {
                    contentDescription = "Поменять счета местами"
                    role = Role.Button
                    onClick { onSwap(); true }
                },
            contentAlignment = Alignment.Center,
        ) { MtIcon("swap_vert", size = 24.dp, tint = IosTheme.colors.tint) }
        if (text.isNotEmpty()) Line(text, IosTheme.type.footnote)
    }
}

/** Where the rate comes from; [resettable] — the amount on the account was typed by hand. */
@Composable
private fun SourceLine(text: String, resettable: Boolean, onRate: () -> Unit) {
    Line(text, IosTheme.type.footnote)
    if (resettable) {
        Box(Modifier.heightIn(min = 44.dp).clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onRate), contentAlignment = Alignment.Center) {
            IosText("По курсу", IosTheme.type.subheadline, IosTheme.colors.tint)
        }
    }
}

/** Only a balance or the amount of the rule: the other words of this place explain the form. */
private fun AmountFieldUi.balance(): BalanceUi? = labelEnd?.takeIf { it.startsWith(BALANCE) || it.startsWith("по правилу") }?.let { BalanceUi(it, labelEndNegative) }

@Composable
internal fun Currency(field: AmountFieldUi) = IosText(field.currency, IosTheme.type.subheadline.copy(fontWeight = FontWeight.Medium), IosTheme.colors.secondary, maxLines = 1)

internal class AccountMenu(val name: String, val accounts: List<AccountChipUi>, val onSelect: (AccountId) -> Unit)

@Composable
internal fun AmountCard(
    field: AmountFieldUi,
    focused: Boolean,
    size: Float,
    balance: BalanceUi?,
    onPlace: (String, Int) -> Unit,
    under: String? = null,
    footer: DebtFooter? = null,
    account: AccountMenu? = null,
    currency: @Composable () -> Unit,
) {
    val colors = IosTheme.colors
    val small = IosTheme.type.subheadline.tabular()
    val color = when {
        field.value.isEmpty() || field.value == "0" -> colors.tertiary
        field.kind == AmountFieldKind.Income -> colors.income
        else -> colors.label
    }
    // Never smaller than the text around it, whatever its size.
    val large = maxOf(size, IosTheme.type.body.fontSize.value * 1.1f)
    val shape = RoundedCornerShape(IosMetrics.Corner)
    // Of two cards the one the keypad types into has an outline.
    val focus = LocalFocusManager.current
    val value by rememberUpdatedState(field.value)
    val place by rememberUpdatedState(onPlace)
    // The whole card takes the keypad, as on Android; the number itself also places the caret.
    val taps = Modifier.pointerInput(Unit) {
        detectTapGestures {
            focus.clearFocus()
            place(value, value.length)
        }
    }
    val outline = if (focused && size == SMALL) Modifier.border(2.dp, colors.tint, shape) else Modifier
    Column(
        Modifier.fillMaxWidth().clip(shape).background(colors.cell).then(outline).then(taps).padding(horizontal = 16.dp, vertical = if (LocalRoomy.current) 14.dp else 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        // The result of an expression takes the place of the label: the envelope under it stays, and nothing moves.
        val sum = typedAmount(field.value, field.code).sum
        val label = if (sum != null) small.copy(fontWeight = FontWeight.SemiBold) else small
        if (account != null) {
            val choices = account.accounts.map { choice -> MenuChoice(choice.name, choice.selected) { account.onSelect(choice.id) } }
            MenuAnchor("${field.label}, ${account.name}", choices) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IosText(field.label, small, colors.secondary, maxLines = 1)
                    MenuPill(account.name)
                }
            }
            if (sum != null || balance != null) Ends(sum.orEmpty(), balance?.text, balance?.negative == true, label, small, if (sum != null) colors.label else colors.secondary)
        } else {
            Ends(sum ?: field.label, balance?.text, balance?.negative == true, label, small, if (sum != null) colors.label else colors.secondary)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).height((large * 1.2f).dp), contentAlignment = Alignment.CenterStart) { DrawnAmount(field, focused, large, color, onPlace) }
            currency()
        }
        (field.hint ?: under)?.let { IosText(it, if (account == null) small else IosTheme.type.footnote.tabular(), colors.secondary) }
        footer?.let { Ends(it.start, it.end, false, small, small, colors.secondary, wraps = true) }
        field.envelope?.let { Ends(it.label, it.amount, it.negative, small, small, if (it.negative) colors.red else colors.secondary, cuts = true) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Ends(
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

/** The amount typed on the keypad: the caret stands where the next digit goes, a tap moves it. */
@Composable
private fun DrawnAmount(field: AmountFieldUi, focused: Boolean, size: Float, color: Color, onPlace: (String, Int) -> Unit) {
    val focus = LocalFocusManager.current
    val value = field.value.ifEmpty { "0" }
    val tint = IosTheme.colors.tint
    val shown = blinking(focused, "$value|${field.caret}")
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val current by rememberUpdatedState(value)
    val placed by rememberUpdatedState(onPlace)
    val place = { position: Int ->
        focus.clearFocus()
        placed(current, position)
    }
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .pointerInput(Unit) { detectTapGestures { at -> layout?.let { place(it.getOffsetForPosition(Offset(at.x, it.size.height / 2f))) } } }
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
            autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = size.sp, stepSize = 1.sp),
        )
    }
}
