package app.moneta.feature.budget.wide

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.Alignment
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.MtAnchoredMenu
import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.core.designsystem.component.denseHeight
import app.moneta.core.designsystem.component.WideButton
import app.moneta.core.designsystem.component.WideButtonStyle
import app.moneta.core.designsystem.component.menuAnchor
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import app.moneta.feature.budget.state.AllocateEditor
import app.moneta.feature.budget.state.AllocationInput
import app.moneta.feature.budget.state.BudgetUiState
import app.moneta.feature.budget.state.EnvelopeMover
import app.moneta.feature.budget.state.EnvelopeUi
import app.moneta.feature.budget.state.MoveEnd
import app.moneta.feature.budget.state.MoveEndUi
import kotlinx.coroutines.launch

private val MENU_WIDTH = 296.dp

/**
 * «Взять из другого конверта» ([take]) or «Перевести в другой конверт»: an amount and the other end; choosing it moves
 * at once. [ends] are those of [EnvelopeMover], [self] — the envelope of the card among them.
 */
@Composable
internal fun MoveBlock(
    state: BudgetUiState.Ready,
    ends: List<MoveEndUi>,
    self: MoveEndUi,
    take: Boolean,
    onMove: (from: MoveEndUi, to: MoveEndUi, amount: Money) -> Unit,
    /** Expands the block once: asked for from the menu of a row. */
    asked: Boolean = false,
    onAsked: () -> Unit = {},
) {
    val digits = CurrencyMinorUnits.of(state.mainCurrency)
    var expanded by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    var anchor by remember { mutableStateOf(Rect.Zero) }
    var choosing by remember { mutableStateOf<Money?>(null) }

    fun expand() {
        val offered = if (take) EnvelopeMover.overspending(self) else self.available
        text = if (offered.amountMinor > 0) AllocateEditor.seed(offered, digits) else ""
        invalid = false
        expanded = true
    }

    fun choose() {
        val typed = (AllocationInput.parse(text, digits) as? AllocationInput.Set)?.takeIf { it.minor > 0 }
        invalid = typed == null
        choosing = typed?.let { Money(it.minor, state.mainCurrency) }
    }

    LaunchedEffect(asked) {
        if (asked) {
            expand()
            onAsked()
        }
    }
    CardAction(
        "swap_horiz",
        if (take) "Взять из другого конверта" else "Перевести в другой конверт",
    ) { if (expanded) expanded = false else expand() }
    if (!expanded) return
    Column(
        Modifier.fillMaxWidth().padding(start = CardSide, end = CardSide, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            AmountField(
                value = text,
                onValueChange = {
                    text = it
                    invalid = false
                },
                description = if (take) "Сколько взять" else "Сколько перевести",
                invalid = invalid,
                onDone = ::choose,
                modifier = Modifier.weight(1f),
            )
            WideButton(
                if (take) "Откуда…" else "Куда…",
                ::choose,
                Modifier.menuAnchor { anchor = it },
                style = WideButtonStyle.Outlined,
            )
        }
        if (invalid) {
            Text("Введите сумму больше нуля", style = MonetaTheme.typography.bodySmall, color = MonetaTheme.colors.error)
        }
    }
    val amount = choosing ?: return
    val entries = EnvelopeMover.choices(ends, self.end).map { other ->
        val after = if (take) other.available - amount else EnvelopeMover.receiverAfter(other, amount)
        MtMenuEntry.Item(
            text = other.name,
            keywords = other.caption.orEmpty(),
            trailing = AllocateEditor.plain(other.available),
            trailingError = after.amountMinor < 0,
            icon = if (other.end == MoveEnd.Free) "account_balance_wallet" else other.envelope?.visual?.icon,
        ) {
            expanded = false
            if (take) onMove(other, self, amount) else onMove(self, other, amount)
        }
    }
    MtAnchoredMenu(anchor, entries, { choosing = null }, searchHint = "Найти конверт", width = MENU_WIDTH)
}

/**
 * «Изменить сумму» of an envelope the table has no row for: the group's own one. As a cell of the table: the text is read
 * the same way and is written on leaving too, Esc drops it.
 */
@Composable
internal fun AmountBlock(state: BudgetUiState.Ready, envelope: EnvelopeUi, actions: CardActions) {
    key(state.month) { MonthAmount(state, envelope, actions) }
}

@Composable
private fun MonthAmount(state: BudgetUiState.Ready, envelope: EnvelopeUi, actions: CardActions) {
    val digits = CurrencyMinorUnits.of(state.mainCurrency)
    val month = state.month
    var typing by remember { mutableStateOf<AmountTyping?>(null) }
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

    fun write(typed: AmountTyping): Boolean {
        if (typed.text == typed.initial) return true
        val input = AllocationInput.parse(typed.text, digits) ?: return false
        actions.writeTyped(envelope, month, input)
        return true
    }

    fun save() {
        val typed = typing ?: return
        if (write(typed)) {
            typing = null
            actions.focusTable()
        } else {
            typing = typed.copy(invalid = true)
        }
    }

    val leaving by rememberUpdatedState { typing?.let { if (!write(it)) actions.notWritten(envelope, it.text) } }
    DisposableEffect(Unit) { onDispose { leaving() } }

    CardAction("edit", "Изменить сумму", AllocateEditor.plain(envelope.allocated.total)) {
        if (typing == null) {
            val seed = AllocateEditor.seed(envelope.allocated.total, digits)
            typing = AmountTyping(seed, seed)
        } else {
            focus.requestFocus()
        }
    }
    val typed = typing ?: return
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(
        Modifier.fillMaxWidth().padding(start = CardSide, end = CardSide, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            AmountField(
                value = typed.text,
                // A browser hands a character over a frame late: after Esc it must not bring the field back.
                onValueChange = { text -> typing = typing?.copy(text = text, invalid = false) },
                description = "Распределено",
                invalid = typed.invalid,
                onDone = {
                    scope.launch {
                        withFrameNanos {}
                        save()
                    }
                },
                modifier = Modifier.weight(1f).focusRequester(focus).onPreviewKeyEvent { event ->
                    if (event.key != Key.Escape || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    // By the press: the release does not come here in a browser.
                    typing = null
                    actions.escaped()
                    true
                },
            )
            WideButton("Сохранить", ::save, style = WideButtonStyle.Outlined)
        }
        if (typed.invalid) {
            Text("Введите сумму", style = MonetaTheme.typography.bodySmall, color = MonetaTheme.colors.error)
        }
    }
}

private data class AmountTyping(val initial: String, val text: String, val invalid: Boolean = false)

/** The amount of a move, as high as the button beside it: the field of a sheet is too heavy for a card. */
@Composable
private fun AmountField(
    value: String,
    onValueChange: (String) -> Unit,
    description: String,
    invalid: Boolean,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MonetaTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(8.dp)
    val frame = when {
        invalid -> colors.error
        focused -> colors.primary
        else -> colors.outlineVariant
    }
    // All of the first text is selected: what is typed takes its place.
    var last by remember { mutableStateOf(TextFieldValue(value, TextRange(0, value.length))) }
    BasicTextField(
        value = if (last.text == value) last else TextFieldValue(value, TextRange(value.length)),
        onValueChange = {
            last = it
            if (it.text != value) onValueChange(it.text)
        },
        modifier = modifier.semantics { contentDescription = description },
        singleLine = true,
        textStyle = MonetaTheme.typography.bodyMedium.copy(
            color = colors.onSurface, textAlign = TextAlign.End, fontFeatureSettings = "tnum",
        ),
        cursorBrush = SolidColor(colors.primary),
        interactionSource = interaction,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        decorationBox = { field ->
            Box(
                Modifier.height(denseHeight(34.dp))
                    .background(colors.surfaceContainerLowest, shape)
                    .border(if (focused || invalid) 2.dp else 1.dp, frame, shape)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.CenterEnd,
            ) { field() }
        },
    )
}
