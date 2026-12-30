package app.moneta.feature.operations.entry

import app.moneta.core.designsystem.component.KeypadFocus
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import app.moneta.core.designsystem.component.MtAdaptiveSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.AmountField
import app.moneta.core.designsystem.component.MtFilterChip
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.money.CurrencyCode
import app.moneta.feature.operations.entry.logic.AmountSlot
import app.moneta.feature.operations.entry.logic.CurrencySheetRow
import app.moneta.feature.operations.entry.logic.SourceLine

private const val RATE_AM_URL = "https://rate.am"
private const val RATE_AM_TEXT = "по данным rate.am"

/** The amount on the receipt and the amount on the account, with the line telling where the rate came from. */
@Composable
internal fun ColumnScope.EntryCurrencyContent(
    state: EntryUiState.Ready,
    foreign: ForeignAmountUi,
    viewModel: EntryViewModel,
    keysFocus: KeypadFocus,
    onPickCurrency: () -> Unit,
) {
    val original = foreign.original
    val focusManager = LocalFocusManager.current
    AmountField(
        value = original.value,
        currency = original.currency,
        label = original.label,
        labelEnd = original.labelEnd,
        labelEndNegative = original.labelEndNegative,
        kind = original.kind,
        compact = true,
        focused = state.keypadVisible && state.focused == AmountSlot.From,
        showCaret = state.keypadVisible && state.focused == AmountSlot.From,
        caret = original.caret,
        onCaret = { position ->
            focusManager.clearFocus()
            keysFocus.requestFocus()
            viewModel.placeCaret(AmountSlot.From, original.value, position)
        },
        modifier = Modifier.clickable {
            focusManager.clearFocus()
            keysFocus.requestFocus()
            viewModel.focus(AmountSlot.From)
        },
        currencyContent = state.currencyChip?.let { chip ->
            { MtFilterChip(chip.label, selected = false, onClick = onPickCurrency, dropdown = true) }
        },
    )
    foreign.source?.let { SourceLineRow(it, onReset = { viewModel.resetAccountAmount(); keysFocus.requestFocus() }) }
    val account = foreign.account
    AmountField(
        value = account.value,
        currency = account.currency,
        label = account.label,
        labelEnd = account.labelEnd,
        labelEndNegative = account.labelEndNegative,
        footer = account.envelope?.label,
        footerEnd = account.envelope?.amount,
        footerNegative = account.envelope?.negative == true,
        kind = account.kind,
        compact = true,
        focused = state.keypadVisible && state.focused == AmountSlot.To,
        showCaret = state.keypadVisible && state.focused == AmountSlot.To,
        caret = account.caret,
        onCaret = { position ->
            focusManager.clearFocus()
            keysFocus.requestFocus()
            viewModel.placeCaret(AmountSlot.To, account.value, position)
        },
        modifier = Modifier.clickable {
            focusManager.clearFocus()
            keysFocus.requestFocus()
            viewModel.focus(AmountSlot.To)
        },
    )
}

@Composable
private fun SourceLineRow(line: SourceLine, onReset: () -> Unit) {
    val colors = MonetaTheme.colors
    val base = withCurrencyGlyphs(line.text)
    val reset = line.resetText?.let { withCurrencyGlyphs(it) }
    val linkStyle = TextLinkStyles(SpanStyle(color = colors.primary, fontWeight = FontWeight.Medium))
    val rateAmStyle = TextLinkStyles(SpanStyle(color = colors.primary, textDecoration = TextDecoration.Underline))
    val text = buildAnnotatedString {
        append(base)
        if (reset != null) {
            append(" · ")
            withLink(LinkAnnotation.Clickable("reset", linkStyle) { onReset() }) { append(reset) }
        }
        if (line.rateAm) {
            append(" · ")
            withLink(LinkAnnotation.Url(RATE_AM_URL, rateAmStyle)) { append(RATE_AM_TEXT) }
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.space1),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon(line.icon, size = 16.dp, tint = colors.onSurfaceVariant)
        Text(text, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant, modifier = Modifier.weight(1f))
    }
}

/** The «Валюта операции» sheet: the account currency (one amount) and the currencies of the purchase. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CurrencySheet(rows: List<CurrencySheetRow>, onPick: (CurrencyCode) -> Unit, onDismiss: () -> Unit) {
    val colors = MonetaTheme.colors
    val typography = MonetaTheme.typography
    // Without `skipPartiallyExpanded`, as before: on a phone the sheet opens half way.
    MtAdaptiveSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState()) {
        Column(Modifier.navigationBarsPadding().padding(bottom = Spacing.space4)) {
            Text(
                "Валюта операции",
                style = typography.titleMedium,
                color = colors.onSurface,
                modifier = Modifier.padding(horizontal = Spacing.space4),
            )
            Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                rows.forEach { row ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .selectable(selected = row.selected, role = Role.RadioButton) {
                                onPick(row.code)
                                onDismiss()
                            }
                            .padding(horizontal = Spacing.space4),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(40.dp).clip(MtShapes.full).background(colors.surfaceContainerHigh),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(withCurrencyGlyphs(row.avatar), style = typography.titleMedium, color = colors.onSurface, maxLines = 1)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(row.code.value, style = typography.bodyLarge, color = colors.onSurface)
                            Text(row.caption, style = typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                        if (row.selected) MtIcon("check", tint = colors.primary)
                    }
                }
            }
        }
    }
}
