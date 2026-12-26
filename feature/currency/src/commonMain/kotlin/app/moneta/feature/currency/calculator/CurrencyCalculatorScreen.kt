package app.moneta.feature.currency.calculator

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withLink
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.moneta.core.designsystem.component.AmountField
import app.moneta.core.designsystem.component.AmountFieldKind
import app.moneta.core.designsystem.component.CalcKey
import app.moneta.core.designsystem.component.CalcKeypad
import app.moneta.core.designsystem.component.MtLeaveQuestion
import app.moneta.core.designsystem.component.calcKeypadHardwareKeys
import app.moneta.core.designsystem.component.rememberKeypadFocus
import app.moneta.core.designsystem.component.MtFilterChip
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Radius
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.money.CurrencyCode
import app.moneta.feature.currency.rates.CurrencyAvatar
import app.moneta.feature.currency.ui.CurrencyTopBar
import org.koin.compose.viewmodel.koinViewModel

private val LANDSCAPE_MAX_HEIGHT = 480.dp
private val LANDSCAPE_KEYPAD_WIDTH = 340.dp

@Composable
internal fun CurrencyCalculatorScreen(
    onBack: () -> Unit,
    viewModel: CurrencyCalculatorViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    CurrencyCalculatorContent(state, onBack, viewModel::onKey, viewModel::selectSource, onSelectRateSource = viewModel::selectRateSource)
}

/** Amount with arithmetic, every currency of the rates list below it and the calculator keypad. Nothing is saved. */
@Composable
internal fun CurrencyCalculatorContent(
    state: CalculatorState,
    onBack: () -> Unit,
    onKey: (CalcKey) -> Unit,
    onSelect: (CurrencyCode) -> Unit,
    modifier: Modifier = Modifier,
    onSelectRateSource: (CalcRateSource) -> Unit = {},
) {
    val colors = MonetaTheme.colors
    // Decided by the window, like on the operation entry: a phone on its side has no height for the keypad below.
    val window = LocalWindowInfo.current.containerSize
    val windowHeight = with(LocalDensity.current) { window.height.toDp() }
    val landscape = window.width > window.height && windowHeight < LANDSCAPE_MAX_HEIGHT
    val content: @Composable (Modifier) -> Unit = { contentModifier ->
        Column(contentModifier) {
            CurrencyTopBar("Калькулятор валют", onBack)
            AmountField(
                value = state.valueText,
                currency = state.sourceSign,
                label = state.sourceLabel,
                labelEnd = state.expressionText,
                kind = AmountFieldKind.Neutral,
                compact = true,
                showCaret = true,
                modifier = Modifier.padding(horizontal = Spacing.space4),
            )
            RateSourceRow(state, onSelectRateSource)
            if (state.loading) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.primary)
                }
            } else {
                LazyColumn(Modifier.weight(1f)) {
                    items(state.rows, key = { it.currency.value }) { row -> CalcRowItem(row, onClick = { onSelect(row.currency) }) }
                }
            }
        }
    }
    // A physical keyboard types into the keypad; Esc leaves the calculator.
    val keysFocus = rememberKeypadFocus()
    // To the shell the calculator is an open editor: a digit typed outside the keypad must not switch the section.
    MtLeaveQuestion(dirty = false, onDiscard = {})
    Box(modifier.fillMaxSize().background(colors.surface).calcKeypadHardwareKeys(keysFocus, onKey, onDismiss = onBack)) {
        if (landscape) {
            Row(Modifier.fillMaxSize()) {
                content(Modifier.weight(1f).fillMaxHeight())
                Box(
                    Modifier
                        .width(LANDSCAPE_KEYPAD_WIDTH)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(topStart = Radius.xl, bottomStart = Radius.xl))
                        .background(colors.surfaceContainerLow)
                        .padding(Spacing.space3),
                ) { CalcKeypad(onKey, Modifier.fillMaxSize(), fillHeight = true) }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                content(Modifier.weight(1f))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(MtShapes.sheet)
                        .background(colors.surfaceContainerLow)
                        .padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space2, bottom = Spacing.space4),
                ) { CalcKeypad(onKey) }
            }
        }
    }
}

@Composable
private fun CalcRowItem(row: CalcRow, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(enabled = row.enabled, onClick = onClick)
            .padding(horizontal = Spacing.space4, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CurrencyAvatar(row.currency)
        Column(Modifier.weight(1f)) {
            Text(row.currency.value, style = MonetaTheme.typography.titleMedium, color = colors.onSurface)
            Text(
                withCurrencyGlyphs(row.sub),
                style = MonetaTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            withCurrencyGlyphs(row.amount ?: "—"),
            style = MonetaTheme.amountTypography.medium,
            color = if (row.amount == null) colors.onSurfaceVariant else colors.onSurface,
            maxLines = 1,
            softWrap = false,
        )
    }
}

private const val RATE_AM_URL = "https://rate.am"

/** The chip of the source with its menu and, beside it, which rate of which day is used. */
@Composable
private fun RateSourceRow(state: CalculatorState, onSelect: (CalcRateSource) -> Unit) {
    val colors = MonetaTheme.colors
    var expanded by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.space4, vertical = Spacing.space2),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            MtFilterChip(
                state.sourceName,
                selected = false,
                onClick = { expanded = true },
                dropdown = true,
                leadingIcon = if (state.rateSource is CalcRateSource.Bank) "account_balance" else "sync",
            )
            DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                Text(
                    "Источник курса",
                    style = MonetaTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Spacing.space4, vertical = Spacing.space1),
                )
                state.sourceOptions.forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(option.name, style = MonetaTheme.typography.bodyLarge, color = colors.onSurface)
                                Text(option.sub, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            }
                        },
                        trailingIcon = if (option.checked) ({ MtIcon("check", tint = colors.primary) }) else null,
                        onClick = {
                            expanded = false
                            onSelect(option.source)
                        },
                    )
                }
            }
        }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
            Text(
                withCurrencyGlyphs(state.sourceCaption),
                style = MonetaTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.End,
            )
            if (state.rateAm) {
                val link = TextLinkStyles(SpanStyle(color = colors.primary, textDecoration = TextDecoration.Underline))
                Text(
                    buildAnnotatedString { withLink(LinkAnnotation.Url(RATE_AM_URL, link)) { append("по данным rate.am") } },
                    style = MonetaTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}
