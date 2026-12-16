package app.moneta.feature.analytics.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.designsystem.component.PeriodBar
import app.moneta.core.designsystem.component.PeriodSheet
import app.moneta.core.designsystem.component.isWideLayout
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.feature.analytics.state.ReportData
import app.moneta.feature.analytics.state.ReportState
import app.moneta.feature.analytics.state.canGoNext
import app.moneta.feature.analytics.state.canGoPrevious
import app.moneta.feature.analytics.state.label
import app.moneta.feature.analytics.state.toPeriod
import app.moneta.feature.analytics.state.toPick
import app.moneta.feature.analytics.state.yearsWithData
import kotlinx.coroutines.delay

/**
 * Common frame of the analytics screens: header (title-large with «назад», or headline-small for the tab root when
 * [onBack] is null), the tab [PeriodBar] with the «Период» sheet when [onPeriodChange] is given, and the
 * [content] list once the report is ready. In the report column of a wide window the period bar is left to the
 * summary next to it; on a wide window the report is at most [maxContentWidth] wide, in the middle.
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
    maxContentWidth: Dp = ReportMaxWidth,
    belowPeriod: (@Composable (ReportData<T>) -> Unit)? = null,
    content: LazyListScope.(ReportData<T>) -> Unit,
) {
    val inPane = LocalInReportPane.current
    val periodChange = onPeriodChange.takeUnless { inPane }
    val wide = isWideLayout()
    val direction = LocalLayoutDirection.current
    BoxWithConstraints(modifier.fillMaxSize()) {
        // The list keeps the whole width (the wheel scrolls it over the margins too), its content stays in the middle.
        val side = if (wide && maxContentWidth != Dp.Unspecified) ((maxWidth - maxContentWidth) / 2).coerceAtLeast(0.dp) else 0.dp
        val bounded = Modifier.padding(horizontal = side)
        Column(Modifier.fillMaxSize()) {
            ReportHeader(title, onBack, titleLeading, rootStyle = onBack == null && !inPane, bounded)
            when (state) {
                ReportState.Loading -> ReportSkeleton(withPeriodBar = periodChange != null, contentPadding, bounded)
                ReportState.NotConfigured -> CenteredNote(
                    icon = "currency_exchange",
                    title = "Нет основной валюты",
                    text = "Аналитика считает всё в основной валюте, как бюджет. Выберите её на вкладке «Бюджет».",
                    modifier = bounded,
                )
                is ReportState.Ready -> {
                    val data = state.data
                    if (periodChange != null) TabPeriodBar(data, periodChange, bounded)
                    if (belowPeriod != null) Box(bounded) { belowPeriod(data) }
                    LazyColumn(
                        Modifier.fillMaxWidth().weight(1f),
                        state = listState,
                        contentPadding = PaddingValues(
                            start = contentPadding.calculateStartPadding(direction) + side,
                            top = contentPadding.calculateTopPadding(),
                            end = contentPadding.calculateEndPadding(direction) + side,
                            bottom = contentPadding.calculateBottomPadding(),
                        ),
                        verticalArrangement = Arrangement.spacedBy(verticalSpacing),
                    ) { content(data) }
                }
            }
        }
    }
}

/** The widest a report gets on a wide window: rows of «name … amount» stay readable. */
internal val ReportMaxWidth = 720.dp

/**
 * Grey cards in place of the report while the book is being built, after [SKELETON_DELAY_MILLIS]: a report that is
 * ready within a frame or two does not flash them.
 */
@Composable
private fun ReportSkeleton(withPeriodBar: Boolean, contentPadding: PaddingValues, modifier: Modifier) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(SKELETON_DELAY_MILLIS)
        visible = true
    }
    if (!visible) return
    Column(modifier.fillMaxSize()) {
        if (withPeriodBar) Spacer(Modifier.height(PeriodBarSlot))
        Column(Modifier.padding(contentPadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SkeletonCardHeights.forEach { height ->
                Box(Modifier.fillMaxWidth().height(height).clip(MtShapes.lg).background(MonetaTheme.colors.surfaceContainerLow))
            }
        }
    }
}

private const val SKELETON_DELAY_MILLIS = 300L

/** The tab [PeriodBar]: 40 dp and the 4 dp under it. */
private val PeriodBarSlot = 44.dp

private val SkeletonCardHeights = listOf(240.dp, 160.dp, 200.dp)

@Composable
private fun ReportHeader(
    title: String,
    onBack: (() -> Unit)?,
    titleLeading: (@Composable () -> Unit)?,
    rootStyle: Boolean,
    modifier: Modifier,
) {
    val colors = MonetaTheme.colors
    val typography = MonetaTheme.typography
    Row(
        modifier.fillMaxWidth().height(64.dp).padding(start = if (onBack == null) 16.dp else 4.dp, end = 16.dp),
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
            style = if (rootStyle) typography.headlineSmall else typography.titleLarge,
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun <T> TabPeriodBar(data: ReportData<T>, onPeriodChange: (AnalyticsPeriod) -> Unit, modifier: Modifier) {
    var sheetOpen by rememberSaveable { mutableStateOf(false) }
    val period = data.period
    PeriodBar(
        label = period.label(),
        onPrevious = { onPeriodChange(period.shift(-1)) },
        onNext = { onPeriodChange(period.shift(1)) },
        onOpen = { sheetOpen = true },
        modifier = modifier.padding(start = 12.dp, end = 12.dp, bottom = 4.dp),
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
    val colors = MonetaTheme.colors
    val typography = MonetaTheme.typography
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
