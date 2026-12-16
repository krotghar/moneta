package app.moneta.feature.analytics.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.moneta.core.analytics.AnalyticsFlow
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.report.periodReview
import app.moneta.core.designsystem.component.CategoryAvatar
import app.moneta.core.designsystem.component.DeltaLabel
import app.moneta.core.designsystem.component.DeltaValue
import app.moneta.core.designsystem.component.MtSegmentedButton
import app.moneta.core.designsystem.component.ReportCard
import app.moneta.core.designsystem.component.isWideLayout
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import app.moneta.core.navigation.AnalyticsCategoryRoute
import app.moneta.core.navigation.AnalyticsIncomeExpenseRoute
import app.moneta.core.navigation.AnalyticsOpsRoute
import app.moneta.core.navigation.AnalyticsReviewRoute
import app.moneta.core.navigation.AnalyticsTopRoute
import app.moneta.feature.analytics.navigation.ReportNav
import app.moneta.feature.analytics.navigation.reportViewModel
import app.moneta.feature.analytics.state.AnalyticsRefs
import app.moneta.feature.analytics.state.ReportData
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.yearMonth

/** The shown month or year and its slides. */
internal class ReviewData(val period: AnalyticsPeriod, val slides: List<ReviewSlide>)

@Composable
internal fun ReviewScreen(route: AnalyticsReviewRoute, nav: ReportNav) {
    val viewModel = reportViewModel<Unit, ReviewData>("review", Unit) { book, period, _ ->
        val shown = reviewPeriod(period, book.today)
        ReviewData(shown, reviewSlides(book.periodReview(shown), book.today))
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    ReportScaffold(
        title = "Итоги",
        state = state,
        onBack = nav.back,
        onPeriodChange = viewModel::setPeriod,
        contentPadding = PaddingValues(0.dp),
        maxContentWidth = Dp.Unspecified,
        belowPeriod = { data ->
            Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) {
                MtSegmentedButton(
                    options = listOf("Месяц", "Год"),
                    selectedIndex = if (data.period is AnalyticsPeriod.Year) 1 else 0,
                    onSelect = { index ->
                        val last = minOf(data.period.lastMonth, data.today.yearMonth)
                        viewModel.setPeriod(if (index == 0) AnalyticsPeriod.Month(last) else AnalyticsPeriod.Year(last.year))
                    },
                    showCheck = false,
                )
            }
        },
    ) { data ->
        if (data.book.isEmpty) {
            item(key = "empty") {
                CenteredNote("insights", "Пока нечего подводить", "Итоги появятся после первых операций на бюджетных счетах.")
            }
            return@ReportScaffold
        }
        item(key = "pager") {
            ReviewPager(data, route.page, Modifier.fillParentMaxHeight(), nav)
        }
    }
}

@Composable
private fun ReviewPager(data: ReportData<ReviewData>, firstPage: Int, modifier: Modifier, nav: ReportNav) {
    val slides = data.report.slides
    val shownPeriod = data.report.period
    var lastPeriod by rememberSaveable { mutableStateOf(shownPeriod.toString()) }
    val pagerState = rememberPagerState(initialPage = firstPage.coerceIn(0, slides.lastIndex)) { slides.size }
    LaunchedEffect(shownPeriod) {
        if (shownPeriod.toString() != lastPeriod) {
            lastPeriod = shownPeriod.toString()
            pagerState.scrollToPage(0)
        }
    }
    val wide = isWideLayout()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp),
            pageSize = if (wide) SlidesSideBySide(slides.size) else PageSize.Fill,
            pageSpacing = 12.dp,
            verticalAlignment = Alignment.Top,
        ) { page ->
            SlidePage(slides[page], data, nav)
        }
        PagerDots(pagerState, slides.size, wide)
    }
}

@Composable
private fun SlidePage(slide: ReviewSlide, data: ReportData<ReviewData>, nav: ReportNav) {
    Column(Modifier.fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = 4.dp)) {
        when (slide) {
            is ReviewSlide.Totals -> TotalsSlide(slide) { nav.open(AnalyticsIncomeExpenseRoute) }
            is ReviewSlide.SavingsRate -> SavingsRateSlide(slide) { nav.open(AnalyticsIncomeExpenseRoute) }
            is ReviewSlide.Categories -> CategoriesSlide(slide, data.refs, nav)
            is ReviewSlide.Biggest -> BiggestSlide(slide, data) { nav.open(AnalyticsTopRoute) }
            is ReviewSlide.Records -> RecordsSlide(slide) { date -> nav.open(AnalyticsOpsRoute(date = date.toString())) }
            is ReviewSlide.Empty -> ReportCard("Итоги", onClick = null) { Note(slide.text) }
        }
    }
}

@Composable
private fun Note(text: String, modifier: Modifier = Modifier) {
    Text(
        withCurrencyGlyphs(text),
        modifier = modifier,
        style = MonetaTheme.typography.bodyMedium,
        color = MonetaTheme.colors.onSurfaceVariant,
    )
}

@Composable
private fun BigAmount(money: Money, sign: AmountSign = AmountSign.None) {
    NumberText(money.text(sign), style = MonetaTheme.amountTypography.large)
}

@Composable
private fun TotalsRow(label: String, money: Money, delta: DeltaValue?) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MonetaTheme.typography.labelLarge, color = MonetaTheme.colors.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { BigAmount(money, if (money.amountMinor < 0) AmountSign.Auto else AmountSign.None) }
            if (delta != null) DeltaLabel(delta)
        }
    }
}

@Composable
private fun TotalsSlide(slide: ReviewSlide.Totals, onClick: () -> Unit) {
    ReportCard(slide.title, onClick, contentSpacing = 16.dp) {
        slide.periodNote?.let { Note(it) }
        TotalsRow("Доходы", slide.income, slide.incomeDelta)
        TotalsRow("Расходы", slide.expense, slide.expenseDelta)
        TotalsRow("Сбережения", slide.savings, slide.savingsDelta)
        slide.transfers?.let { (label, amount) ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Note(label, Modifier.weight(1f))
                NumberText(amount, style = MonetaTheme.typography.bodyMedium, color = MonetaTheme.colors.onSurfaceVariant)
            }
        }
        slide.baseNote?.let { Note(it) }
    }
}

@Composable
private fun SavingsRateSlide(slide: ReviewSlide.SavingsRate, onClick: () -> Unit) {
    ReportCard("Норма сбережений", onClick, contentSpacing = 12.dp) {
        if (slide.rate != null) {
            NumberText(slide.text, style = MonetaTheme.amountTypography.hero)
        } else {
            Note(slide.text)
        }
        slide.average?.let { Note(it) }
        slide.base?.let { Note(it) }
        slide.best?.let { best ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                MtIcon("emoji_events", size = 18.dp, tint = MonetaTheme.colors.primary)
                Text("Лучшая норма за $best мес.", style = MonetaTheme.typography.labelLarge, color = MonetaTheme.colors.primary)
            }
        }
    }
}

@Composable
private fun CategoriesSlide(slide: ReviewSlide.Categories, refs: AnalyticsRefs, nav: ReportNav) {
    val target = (slide.rising?.categoryId ?: slide.largest?.categoryId)
    ReportCard(
        "Категории",
        onClick = target?.let { id -> { nav.open(AnalyticsCategoryRoute(id.value.toString())) } },
        contentSpacing = 12.dp,
    ) {
        slide.note?.let { Note(it) }
        slide.rising?.let { CategoryMove(it.categoryId, it.delta.current.text(), it.delta.toDeltaValue(withCurrency = true, withPercent = true), deltaHintText(it.hint), refs) }
        slide.largest?.let { CategoryMove(it.categoryId, it.amount.text(), null, percentText(it.share), refs) }
        slide.falling?.let {
            Note("Сильнее всего снизилась")
            CategoryMove(it.categoryId, it.delta.current.text(), it.delta.toDeltaValue(withCurrency = true, withPercent = true), null, refs)
        }
    }
}

@Composable
private fun CategoryMove(id: CategoryId, amount: String, delta: DeltaValue?, hint: String?, refs: AnalyticsRefs) {
    val colors = MonetaTheme.colors
    val avatar = refs.avatar(id)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        CategoryAvatar(avatar.icon, avatar.color, size = 40.dp, iconSize = 22.dp)
        Column(Modifier.weight(1f)) {
            Text(
                refs.categoryName(id),
                style = MonetaTheme.typography.titleMedium,
                color = colors.onSurface,
                maxLines = 2,
            )
            hint?.let { Text(it, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
        }
        Column(horizontalAlignment = Alignment.End) {
            NumberText(amount, style = MonetaTheme.amountTypography.small)
            if (delta != null && delta != DeltaValue.New) DeltaLabel(delta)
        }
    }
}

@Composable
private fun BiggestSlide(slide: ReviewSlide.Biggest, data: ReportData<ReviewData>, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    val flow: AnalyticsFlow = slide.flow
    val avatar = data.refs.avatar(flow.categoryId)
    ReportCard("Крупнейшая трата", onClick, contentSpacing = 12.dp) {
        NumberText(flow.amount.text(AmountSign.None), style = MonetaTheme.amountTypography.large)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            CategoryAvatar(avatar.icon, avatar.color, size = 40.dp, iconSize = 22.dp)
            Column(Modifier.weight(1f)) {
                Text(data.refs.categoryPathName(flow.categoryId), style = MonetaTheme.typography.titleMedium, color = colors.onSurface, maxLines = 2)
                val place = flow.comment?.takeIf { it.isNotBlank() } ?: data.refs.payeeName(flow.payeeId)
                Text(
                    listOfNotNull(dayText(flow.date, data.today), place).joinToString(" · "),
                    style = MonetaTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 2,
                )
            }
        }
        slide.shareText?.let { Note(it) }
    }
}

@Composable
private fun RecordsSlide(slide: ReviewSlide.Records, onOpenDay: (LocalDate) -> Unit) {
    ReportCard("Рекорды", onClick = null, contentSpacing = 4.dp) {
        slide.rows.forEach { row -> RecordLine(row, onOpenDay) }
    }
}

@Composable
private fun RecordLine(row: RecordRow, onOpenDay: (LocalDate) -> Unit) {
    val colors = MonetaTheme.colors
    val date = row.date
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (date != null) Modifier.clickable(role = Role.Button) { onOpenDay(date) } else Modifier)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon(row.icon, size = 24.dp, tint = colors.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(row.title, style = MonetaTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = colors.onSurface)
            row.note?.let { Text(it, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
        }
        NumberText(row.value, style = MonetaTheme.amountTypography.small)
    }
}

@Composable
private fun PagerDots(state: PagerState, count: Int, wide: Boolean) {
    val colors = MonetaTheme.colors
    val scope = rememberCoroutineScope()
    // On a wide window several slides are in view at once: their dots are all lit (not the one peeking at the edge).
    val shown = if (wide) {
        val perView = with(state.layoutInfo) {
            // Nothing measured before the first layout.
            if (pageSize <= 0) 1 else slidesInView(viewportSize.width - beforeContentPadding - afterContentPadding, pageSize, pageSpacing)
        }
        litSlides(state.currentPage, count, perView)
    } else {
        state.currentPage..state.currentPage
    }
    Row(
        Modifier.fillMaxWidth().padding(bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (wide) {
            SlideArrow("chevron_left", "Предыдущий слайд", state.canScrollBackward) {
                scope.launch { state.animateScrollToPage(state.currentPage - 1) }
            }
        }
        repeat(count) { index ->
            Box(
                Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .semantics { contentDescription = "Слайд ${index + 1} из $count" }
                    .clickable(role = Role.Button) { scope.launch { state.animateScrollToPage(index) } },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (index in shown) colors.primary else colors.outlineVariant),
                )
            }
        }
        if (wide) {
            SlideArrow("chevron_right", "Следующий слайд", state.canScrollForward) {
                scope.launch { state.animateScrollToPage(state.currentPage + 1) }
            }
        }
    }
}

/** «←»/«→» under the slides of a wide window: a mouse does not swipe. */
@Composable
private fun SlideArrow(icon: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    IconButton(onClick = onClick, enabled = enabled) {
        MtIcon(icon, tint = if (enabled) colors.onSurface else colors.outlineVariant, contentDescription = description)
    }
}

/**
 * Slides of a wide window: as many of at least [SLIDE_MIN_WIDTH] as fit, up to three and no more than there are,
 * sharing the width evenly.
 */
private data class SlidesSideBySide(private val slides: Int) : PageSize {
    override fun Density.calculateMainAxisPageSize(availableSpace: Int, pageSpacing: Int): Int {
        val count = slidesInView(availableSpace, SLIDE_MIN_WIDTH.roundToPx(), pageSpacing, slides)
        return (availableSpace - (count - 1) * pageSpacing) / count
    }
}

/**
 * How many slides of [slideWidth] fit side by side into [width] with [spacing] between them: one to three, and no
 * more than [slides] when given.
 */
internal fun slidesInView(width: Int, slideWidth: Int, spacing: Int, slides: Int = MAX_SLIDES_IN_VIEW): Int =
    ((width + spacing) / (slideWidth + spacing).coerceAtLeast(1)).coerceIn(1, slides.coerceIn(1, MAX_SLIDES_IN_VIEW))

/** The slides in view when the pager is at [current]: [perView] of [count] from it, the last ones at the end. */
internal fun litSlides(current: Int, count: Int, perView: Int): IntRange {
    val shown = perView.coerceIn(1, count.coerceAtLeast(1))
    val first = current.coerceAtMost(count - shown).coerceAtLeast(0)
    return first until first + shown
}

private const val MAX_SLIDES_IN_VIEW = 3

private val SLIDE_MIN_WIDTH = 360.dp
