package app.moneytracker.feature.currency.rates

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.moneytracker.core.designsystem.component.ButtonVariant
import app.moneytracker.core.designsystem.component.ListHeader
import app.moneytracker.core.designsystem.component.MtButton
import app.moneytracker.core.designsystem.component.MtExtendedFab
import app.moneytracker.core.designsystem.format.currencySymbol
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.icon.MtIcons
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.MtShapes
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.core.designsystem.theme.withCurrencyGlyphs
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.rate.RateSource
import app.moneytracker.feature.currency.ui.CurrencyTopBar
import app.moneytracker.feature.currency.ui.formatDate
import app.moneytracker.feature.currency.ui.formatRate
import app.moneytracker.feature.currency.ui.refreshStatusText
import app.moneytracker.feature.currency.ui.sourceLabel
import kotlinx.datetime.LocalDate
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun CurrencyRatesScreen(
    onBack: () -> Unit,
    onOpenCurrency: (CurrencyCode) -> Unit,
    onOpenCalculator: () -> Unit,
    viewModel: CurrencyRatesViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    CurrencyRatesContent(state, onBack, viewModel::refresh, onOpenCurrency, onOpenCalculator)
}

/** List of tracked currencies with their rate to AMD and the refresh card on top. */
@Composable
internal fun CurrencyRatesContent(
    state: CurrencyRatesState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenCurrency: (CurrencyCode) -> Unit,
    onOpenCalculator: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MoneyTrackerTheme.colors
    Column(modifier.fillMaxSize().background(colors.surface)) {
        CurrencyTopBar("Курсы валют", onBack)
        Box(Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
                item { RefreshCard(state.refresh, state.today, onRefresh) }
                item { ListHeader("Курс к драму") }
                if (state.rows.isEmpty()) {
                    item {
                        Text(
                            "Курсы нужны, когда есть счёт в другой валюте. Добавьте такой счёт — курс загрузится сам.",
                            style = MoneyTrackerTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = Spacing.space4, vertical = Spacing.space2),
                        )
                    }
                }
                items(state.rows, key = { it.currency.value }) { row ->
                    RateRow(row, state.today, onClick = { onOpenCurrency(row.currency) })
                }
            }
            MtExtendedFab(
                "Калькулятор",
                onOpenCalculator,
                Modifier.align(Alignment.BottomEnd).padding(Spacing.space4),
                icon = "calculate",
            )
        }
    }
}

@Composable
private fun RefreshCard(status: RefreshStatus, today: LocalDate, onRefresh: () -> Unit) {
    val colors = MoneyTrackerTheme.colors
    val statusText = refreshStatusText(status, today)
    val inProgress = status == RefreshStatus.InProgress
    Column(
        Modifier
            .padding(horizontal = Spacing.space4)
            .fillMaxWidth()
            .clip(MtShapes.lg)
            .background(colors.surfaceContainerLow)
            .padding(Spacing.space4),
        verticalArrangement = Arrangement.spacedBy(Spacing.space3),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space3), verticalAlignment = Alignment.Top) {
            MtIcon("sync", tint = colors.primary)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("ЦБ Армении · раз в день", style = MoneyTrackerTheme.typography.titleSmall, color = colors.onSurface)
                Text(
                    statusText.text,
                    style = MoneyTrackerTheme.typography.bodySmall,
                    color = if (statusText.isError) colors.error else colors.onSurfaceVariant,
                )
            }
        }
        if (inProgress) LinearProgressIndicator(Modifier.fillMaxWidth(), color = colors.primary)
        MtButton(
            text = "Обновить",
            onClick = onRefresh,
            variant = ButtonVariant.Tonal,
            icon = "sync",
            enabled = !inProgress,
        )
    }
}

@Composable
private fun RateRow(row: CurrencyRateRow, today: LocalDate, onClick: () -> Unit) {
    val colors = MoneyTrackerTheme.colors
    val rate = row.rate
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = Spacing.space4, vertical = Spacing.space2),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CurrencyAvatar(row.currency)
        Column(Modifier.weight(1f)) {
            Text(row.currency.value, style = MoneyTrackerTheme.typography.titleMedium, color = colors.onSurface)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space1), verticalAlignment = Alignment.CenterVertically) {
                if (rate?.source == RateSource.MANUAL) MtIcon(MtIcons.MANUAL, size = 14.dp, tint = colors.onSurfaceVariant)
                Text(
                    if (rate == null) "курса ещё нет" else "${formatDate(rate.date, today)} · ${sourceLabel(rate.source, short = true)}",
                    style = MoneyTrackerTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (rate != null) {
            Text(
                withCurrencyGlyphs("${formatRate(rate.rate)} ֏"),
                style = MoneyTrackerTheme.amountTypography.medium,
                color = colors.onSurface,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
internal fun CurrencyAvatar(currency: CurrencyCode) {
    val colors = MoneyTrackerTheme.colors
    Box(
        Modifier.size(40.dp).clip(MtShapes.full).background(colors.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            withCurrencyGlyphs(currencySymbol(currency).take(3)),
            style = MoneyTrackerTheme.typography.titleSmall,
            color = colors.onSurfaceVariant,
            maxLines = 1,
        )
    }
}
