package app.moneta.feature.operations.ios

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.AmountFieldKind
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.ios.amountSize
import app.moneta.core.designsystem.ios.IosEnds
import app.moneta.core.designsystem.ios.IosAmountRow
import app.moneta.core.designsystem.ios.IosAmountNumber
import app.moneta.core.designsystem.ios.IosAmountCard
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
    val large = IosTheme.type.amountSize(size)
    // Of two cards the one the keypad types into has an outline.
    val focus = LocalFocusManager.current
    val value by rememberUpdatedState(field.value)
    val place by rememberUpdatedState(onPlace)
    // The whole card takes the keypad, as on Android; the number itself also places the caret.
    IosAmountCard(
        vertical = if (LocalRoomy.current) 14.dp else 10.dp,
        outlined = focused && size == SMALL,
        onTap = {
            focus.clearFocus()
            place(value, value.length)
        },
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
            if (sum != null || balance != null) IosEnds(sum.orEmpty(), balance?.text, balance?.negative == true, label, small, if (sum != null) colors.label else colors.secondary)
        } else {
            IosEnds(sum ?: field.label, balance?.text, balance?.negative == true, label, small, if (sum != null) colors.label else colors.secondary)
        }
        IosAmountRow(large, currency) {
            val typed = field.value.ifEmpty { "0" }
            IosAmountNumber(
                typed,
                field.caret ?: typed.length,
                focused,
                large,
                color,
                spoken = "${field.label}, ${spokenAmount("$typed ${field.currency}")}",
            ) { text, position ->
                focus.clearFocus()
                place(text, position)
            }
        }
        (field.hint ?: under)?.let { IosText(it, if (account == null) small else IosTheme.type.footnote.tabular(), colors.secondary) }
        footer?.let { IosEnds(it.start, it.end, false, small, small, colors.secondary, wraps = true) }
        field.envelope?.let { IosEnds(it.label, it.amount, it.negative, small, small, if (it.negative) colors.red else colors.secondary, cuts = true) }
    }
}
