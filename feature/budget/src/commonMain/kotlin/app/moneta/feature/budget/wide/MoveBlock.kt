package app.moneta.feature.budget.wide

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.MtAnchoredMenu
import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.core.designsystem.component.TextInputField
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
import app.moneta.feature.budget.state.MoveEnd
import app.moneta.feature.budget.state.MoveEndUi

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
        TextInputField(
            icon = "payments",
            value = text,
            onValueChange = {
                text = it
                invalid = false
            },
            placeholder = if (take) "Сколько взять" else "Сколько перевести",
            isError = invalid,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { choose() }),
        )
        if (invalid) {
            Text("Введите сумму больше нуля", style = MonetaTheme.typography.bodySmall, color = MonetaTheme.colors.error)
        }
        WideButton(
            if (take) "Откуда…" else "Куда…",
            ::choose,
            Modifier.menuAnchor { anchor = it },
            style = WideButtonStyle.Outlined,
        )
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
