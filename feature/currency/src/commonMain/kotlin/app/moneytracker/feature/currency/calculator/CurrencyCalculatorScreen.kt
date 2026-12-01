package app.moneytracker.feature.currency.calculator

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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.moneytracker.core.designsystem.component.AmountField
import app.moneytracker.core.designsystem.component.AmountFieldKind
import app.moneytracker.core.designsystem.component.CalcKey
import app.moneytracker.core.designsystem.component.CalcKeypad
import app.moneytracker.core.designsystem.component.ListHeader
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.MtShapes
import app.moneytracker.core.designsystem.theme.Radius
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.core.designsystem.theme.withCurrencyGlyphs
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.feature.currency.rates.CurrencyAvatar
import app.moneytracker.feature.currency.ui.CurrencyTopBar
import app.moneytracker.feature.currency.ui.formatDate
import org.koin.compose.viewmodel.koinViewModel

private val LANDSCAPE_MAX_HEIGHT = 480.dp
private val LANDSCAPE_KEYPAD_WIDTH = 340.dp

@Composable
internal fun CurrencyCalculatorScreen(
    onBack: () -> Unit,
    viewModel: CurrencyCalculatorViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    CurrencyCalculatorContent(state, onBack, viewModel::onKey, viewModel::selectSource)
}

/** Amount with arithmetic, every currency of the rates list below it and the calculator keypad. Nothing is saved. */
@Composable
internal fun CurrencyCalculatorContent(
    state: CalculatorState,
    onBack: () -> Unit,
    onKey: (CalcKey) -> Unit,
    onSelect: (CurrencyCode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MoneyTrackerTheme.colors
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
            ListHeader(
                if (state.rateDate == null) "По курсу ЦБ Армении" else "По курсу ЦБ Армении на ${formatDate(state.rateDate, state.today)}",
                icon = "sync",
                iconTint = colors.onSurfaceVariant,
            )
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
    Box(modifier.fillMaxSize().background(colors.surface)) {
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
    val colors = MoneyTrackerTheme.colors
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
            Text(row.currency.value, style = MoneyTrackerTheme.typography.titleMedium, color = colors.onSurface)
            Text(
                withCurrencyGlyphs(row.sub),
                style = MoneyTrackerTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            withCurrencyGlyphs(row.amount ?: "—"),
            style = MoneyTrackerTheme.amountTypography.medium,
            color = if (row.amount == null) colors.onSurfaceVariant else colors.onSurface,
            maxLines = 1,
            softWrap = false,
        )
    }
}
