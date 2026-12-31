package app.moneta.feature.operations.entry

import app.moneta.core.designsystem.component.KeypadFocus
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import app.moneta.core.designsystem.component.AmountField
import app.moneta.core.designsystem.component.MtFilterChip
import app.moneta.core.designsystem.component.RateLine
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.model.account.AccountId
import app.moneta.feature.operations.entry.logic.AmountSlot

/** The two amounts of a transfer between currencies with the rate between them (EntryFx of the canvas). */
@Composable
internal fun ColumnScope.EntryFxContent(state: EntryUiState.Ready, viewModel: EntryViewModel, keysFocus: KeypadFocus) {
    val to = requireNotNull(state.to)
    val focusManager = LocalFocusManager.current
    AmountField(
        value = state.from.value,
        currency = state.from.currency,
        label = state.from.label,
        labelEnd = state.from.labelEnd,
        labelEndNegative = state.from.labelEndNegative,
        footer = state.from.envelope?.label,
        footerEnd = state.from.envelope?.amount,
        footerNegative = state.from.envelope?.negative == true,
        kind = state.from.kind,
        compact = true,
        focused = state.keypadVisible && state.focused == AmountSlot.From,
        showCaret = state.keypadVisible && state.focused == AmountSlot.From,
        caret = state.from.caret,
        onCaret = { position ->
            focusManager.clearFocus()
            keysFocus.requestFocus()
            viewModel.placeCaret(AmountSlot.From, state.from.value, position)
        },
        modifier = Modifier.clickable {
            focusManager.clearFocus()
            keysFocus.requestFocus()
            viewModel.focus(AmountSlot.From)
        },
        labelContent = { AccountDropdown(state.from.label, state.fromAccountName, state.fromAccounts, { viewModel.selectAccount(it); keysFocus.requestFocus() }, keysFocus::requestFocus) },
    )
    RateLine(text = state.rateText.orEmpty(), onSwap = { viewModel.swapAccounts(); keysFocus.requestFocus() })
    AmountField(
        value = to.value,
        currency = to.currency,
        label = to.label,
        labelEnd = to.labelEnd,
        labelEndNegative = to.labelEndNegative,
        footer = to.envelope?.label,
        footerEnd = to.envelope?.amount,
        footerNegative = to.envelope?.negative == true,
        kind = to.kind,
        compact = true,
        focused = state.keypadVisible && state.focused == AmountSlot.To,
        showCaret = state.keypadVisible && state.focused == AmountSlot.To,
        caret = to.caret,
        onCaret = { position ->
            focusManager.clearFocus()
            keysFocus.requestFocus()
            viewModel.placeCaret(AmountSlot.To, to.value, position)
        },
        hint = state.dayHint,
        modifier = Modifier.clickable {
            focusManager.clearFocus()
            keysFocus.requestFocus()
            viewModel.focus(AmountSlot.To)
        },
        labelContent = { AccountDropdown(to.label, state.toAccountName, state.toAccounts, { viewModel.selectToAccount(it); keysFocus.requestFocus() }, keysFocus::requestFocus) },
    )
}

@Composable
private fun AccountDropdown(
    caption: String,
    selectedName: String,
    accounts: List<AccountChipUi>,
    onSelect: (AccountId) -> Unit,
    onDismiss: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Text(caption, style = MonetaTheme.typography.labelMedium, color = MonetaTheme.colors.onSurfaceVariant)
    Box {
        MtFilterChip(selectedName, selected = false, onClick = { expanded = true }, dropdown = true, compact = true, shrinks = true)
        DropdownMenu(expanded, onDismissRequest = { expanded = false; onDismiss() }) {
            accounts.forEach { account ->
                DropdownMenuItem(
                    text = { Text(account.name) },
                    onClick = {
                        expanded = false
                        onSelect(account.id)
                    },
                )
            }
        }
    }
}
