package app.moneta.feature.currency.rates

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
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.ListHeader
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtExtendedFab
import app.moneta.core.designsystem.format.currencySymbol
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.text.SectionName
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.rate.RateSource
import app.moneta.core.rates.di.rateSourcesReachable
import app.moneta.feature.currency.ui.CurrencyTopBar
import app.moneta.feature.currency.ui.formatDate
import app.moneta.feature.currency.ui.formatRate
import app.moneta.feature.currency.ui.refreshStatusText
import app.moneta.feature.currency.ui.sourceLabel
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
    // The browser gets the rates only from the sync server: there is nothing to refresh by hand.
    val onRefresh = if (rateSourcesReachable) viewModel::refresh else null
    CurrencyRatesContent(state, onBack, onRefresh, onOpenCurrency, onOpenCalculator)
}

/** List of tracked currencies with their rate to AMD and the refresh card on top. */
@Composable
internal fun CurrencyRatesContent(
    state: CurrencyRatesState,
    onBack: () -> Unit,
    onRefresh: (() -> Unit)?,
    onOpenCurrency: (CurrencyCode) -> Unit,
    onOpenCalculator: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MonetaTheme.colors
    Column(modifier.fillMaxSize().background(colors.surface)) {
        CurrencyTopBar(SectionName.Rates.title, onBack)
        Box(Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
                item { RefreshCard(state.refresh, state.today, onRefresh) }
                item { ListHeader("Курс к драму") }
                if (state.rows.isEmpty()) {
                    item {
                        Text(
                            "Курсы нужны, когда есть счёт в другой валюте. Добавьте такой счёт — курс загрузится сам.",
                            style = MonetaTheme.typography.bodyMedium,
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
private fun RefreshCard(status: RefreshStatus, today: LocalDate, onRefresh: (() -> Unit)?) {
    val colors = MonetaTheme.colors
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
                Text("ЦБ Армении · раз в день", style = MonetaTheme.typography.titleSmall, color = colors.onSurface)
                Text(
                    statusText.text,
                    style = MonetaTheme.typography.bodySmall,
                    color = if (statusText.isError) colors.error else colors.onSurfaceVariant,
                )
            }
        }
        if (inProgress) LinearProgressIndicator(Modifier.fillMaxWidth(), color = colors.primary)
        if (onRefresh != null) {
            MtButton(
                text = "Обновить",
                onClick = onRefresh,
                variant = ButtonVariant.Tonal,
                icon = "sync",
                enabled = !inProgress,
            )
        }
    }
}

@Composable
private fun RateRow(row: CurrencyRateRow, today: LocalDate, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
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
            Text(row.currency.value, style = MonetaTheme.typography.titleMedium, color = colors.onSurface)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space1), verticalAlignment = Alignment.CenterVertically) {
                if (rate?.source == RateSource.MANUAL) MtIcon(MtIcons.MANUAL, size = 14.dp, tint = colors.onSurfaceVariant)
                Text(
                    if (rate == null) "курса ещё нет" else "${formatDate(rate.date, today)} · ${sourceLabel(rate.source, short = true)}",
                    style = MonetaTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (rate != null) {
            Text(
                withCurrencyGlyphs("${formatRate(rate.rate)} ֏"),
                style = MonetaTheme.amountTypography.medium,
                color = colors.onSurface,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
internal fun CurrencyAvatar(currency: CurrencyCode) {
    val colors = MonetaTheme.colors
    Box(
        Modifier.size(40.dp).clip(MtShapes.full).background(colors.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            withCurrencyGlyphs(currencySymbol(currency).take(3)),
            style = MonetaTheme.typography.titleSmall,
            color = colors.onSurfaceVariant,
            maxLines = 1,
        )
    }
}
