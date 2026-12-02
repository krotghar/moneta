package app.moneytracker.feature.analytics.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.designsystem.component.PeriodBar
import app.moneytracker.core.designsystem.component.PeriodSheet
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.feature.analytics.state.ReportData
import app.moneytracker.feature.analytics.state.ReportState
import app.moneytracker.feature.analytics.state.canGoNext
import app.moneytracker.feature.analytics.state.canGoPrevious
import app.moneytracker.feature.analytics.state.label
import app.moneytracker.feature.analytics.state.toPeriod
import app.moneytracker.feature.analytics.state.toPick
import app.moneytracker.feature.analytics.state.yearsWithData

/** Bottom padding of a list under an extended FAB: 56 + 16 + a gap. */
internal val FabListPadding: Dp = 88.dp

/**
 * Common frame of the analytics screens: header (title-large with «назад», or headline-small for the tab root when
 * [onBack] is null), the tab [PeriodBar] with the «Период» sheet when [onPeriodChange] is given, and the
 * [content] list once the report is ready. [fab] sits in the bottom-right corner over the list.
 */
@Composable
internal fun <T> ReportScaffold(
    title: String,
    state: ReportState<T>,
    onBack: (() -> Unit)?,
    onPeriodChange: ((AnalyticsPeriod) -> Unit)?,
    modifier: Modifier = Modifier,
    titleLeading: (@Composable () -> Unit)? = null,
    listState: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
    verticalSpacing: Dp = 0.dp,
    belowPeriod: (@Composable (ReportData<T>) -> Unit)? = null,
    fab: (@Composable BoxScope.(ReportData<T>) -> Unit)? = null,
    content: LazyListScope.(ReportData<T>) -> Unit,
) {
    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            ReportHeader(title, onBack, titleLeading)
            when (state) {
                ReportState.Loading -> Unit
                ReportState.NotConfigured -> CenteredNote(
                    icon = "currency_exchange",
                    title = "Нет основной валюты",
                    text = "Аналитика считает всё в основной валюте, как бюджет. Выберите её на вкладке «Бюджет».",
                )
                is ReportState.Ready -> {
                    val data = state.data
                    if (onPeriodChange != null) TabPeriodBar(data, onPeriodChange)
                    belowPeriod?.invoke(data)
                    LazyColumn(
                        Modifier.fillMaxWidth().weight(1f),
                        state = listState,
                        contentPadding = contentPadding,
                        verticalArrangement = Arrangement.spacedBy(verticalSpacing),
                    ) { content(data) }
                }
            }
        }
        if (state is ReportState.Ready && fab != null) fab(state.data)
    }
}

@Composable
private fun ReportHeader(title: String, onBack: (() -> Unit)?, titleLeading: (@Composable () -> Unit)?) {
    val colors = MoneyTrackerTheme.colors
    val typography = MoneyTrackerTheme.typography
    Row(
        Modifier.fillMaxWidth().height(64.dp).padding(start = if (onBack == null) 16.dp else 4.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (titleLeading == null) 4.dp else 8.dp),
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                MtIcon("arrow_back", tint = colors.onSurface, contentDescription = "Назад")
            }
        }
        titleLeading?.invoke()
        Text(
            title,
            style = if (onBack == null) typography.headlineSmall else typography.titleLarge,
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun <T> TabPeriodBar(data: ReportData<T>, onPeriodChange: (AnalyticsPeriod) -> Unit) {
    var sheetOpen by rememberSaveable { mutableStateOf(false) }
    val period = data.period
    PeriodBar(
        label = period.label(),
        onPrevious = { onPeriodChange(period.shift(-1)) },
        onNext = { onPeriodChange(period.shift(1)) },
        onOpen = { sheetOpen = true },
        modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 4.dp),
        previousEnabled = period.canGoPrevious(data.book.historyStart),
        nextEnabled = period.canGoNext(data.today),
    )
    if (sheetOpen) {
        PeriodSheet(
            initial = period.toPick(),
            today = data.today,
            years = data.book.yearsWithData(),
            onApply = { pick ->
                sheetOpen = false
                onPeriodChange(pick.toPeriod())
            },
            onDismiss = { sheetOpen = false },
        )
    }
}

/** Empty / «мало истории» state in the middle of a screen: icon 48, title, text and optional actions under them. */
@Composable
internal fun CenteredNote(
    icon: String,
    title: String,
    text: String,
    modifier: Modifier = Modifier,
    actions: (@Composable () -> Unit)? = null,
) {
    val colors = MoneyTrackerTheme.colors
    val typography = MoneyTrackerTheme.typography
    Column(
        modifier.fillMaxWidth().padding(start = 32.dp, end = 32.dp, top = 96.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MtIcon(icon, size = 48.dp, tint = colors.onSurfaceVariant)
        Text(title, style = typography.titleMedium, color = colors.onSurface, textAlign = TextAlign.Center)
        Text(text, style = typography.bodyMedium, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
        actions?.invoke()
    }
}
