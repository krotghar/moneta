package app.moneta.feature.analytics.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.report.Delta
import app.moneta.core.analytics.report.periodReview
import app.moneta.core.designsystem.component.DeltaValue
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.ios.FittedText
import app.moneta.core.designsystem.ios.IosHeroStyle
import app.moneta.core.designsystem.ios.IosMetrics
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.WordsText
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.designsystem.ios.tabular
import app.moneta.feature.analytics.state.AnalyticsRefs
import app.moneta.feature.analytics.state.ReportData
import app.moneta.feature.analytics.ui.ReviewSlide
import app.moneta.feature.analytics.ui.dayText
import app.moneta.feature.analytics.ui.deltaHintText
import app.moneta.feature.analytics.ui.percentText
import app.moneta.feature.analytics.ui.reviewPeriod
import app.moneta.feature.analytics.ui.reviewSlides
import app.moneta.feature.analytics.ui.text
import app.moneta.feature.analytics.ui.toDeltaValue
import kotlinx.coroutines.launch
import kotlinx.datetime.yearMonth
import org.koin.core.Koin

/** One figure of a slide; [onClick] — the report it comes from. */
private class FigureUi(val label: String, val value: String, val notes: List<String> = emptyList(), val onClick: (() -> Unit)? = null)

private val slideColors = listOf(0xFF1E6A5A, 0xFF3F5194, 0xFF135A63, 0xFF8A4A12, 0xFF6D3F86).map(::Color)

internal fun reviewPage(koin: Koin, navigator: IosAnalyticsNavigator) = ReportPage(
    koin, Unit, navigator,
    { book, period, _ ->
        val shown = reviewPeriod(period, book.today)
        shown to reviewSlides(book.periodReview(shown), book.today)
    },
) { data, _, page ->
    val (period, slides) = data.report
    +ReportItem.Segments("kind", listOf("Месяц", "Год"), if (data.period is AnalyticsPeriod.Year) 1 else 0) { index ->
        val last = minOf(data.period.lastMonth, data.today.yearMonth)
        page.setPeriod(if (index == 1) AnalyticsPeriod.Year(last.year) else AnalyticsPeriod.Month(last))
    }
    val figures = slides.map { figures(it, data, navigator) }
    // Another period starts from its first slide.
    +ReportItem.Slides("slides-$period", figures.map { slide -> { SlideFigures(slide) } })
}

private fun figures(slide: ReviewSlide, data: ReportData<*>, navigator: IosAnalyticsNavigator): List<FigureUi> {
    val refs = data.refs
    fun open(kind: IosReportKind, id: String? = null) = { navigator.openReport(IosReport(kind, id)) }
    return when (slide) {
        is ReviewSlide.Totals -> {
            val money = open(IosReportKind.IncomeExpense)
            fun against(delta: DeltaValue?) = listOfNotNull(delta?.words(slide.baseNote))
            listOf(
                FigureUi("Доходы", slide.income.text(), against(slide.incomeDelta), money),
                FigureUi("Расходы", slide.expense.text(), against(slide.expenseDelta), money),
                FigureUi(
                    "Сбережения", slide.savings.text(),
                    against(slide.savingsDelta) + listOfNotNull(slide.transfers?.let { (label, amount) -> "$label $amount" }), money,
                ),
            )
        }
        is ReviewSlide.SavingsRate -> listOf(
            FigureUi(
                "Норма сбережений", if (slide.rate == null) "—" else slide.text,
                listOfNotNull(slide.text.takeIf { slide.rate == null }, slide.average, slide.base, slide.best?.let { "лучшая за $it мес." }),
                open(IosReportKind.IncomeExpense),
            ),
        )
        is ReviewSlide.Categories -> listOfNotNull(
            slide.rising?.let { FigureUi("Больше всего выросло", refs.categoryName(it.categoryId), listOfNotNull(moved(it.delta), deltaHintText(it.hint)), open(IosReportKind.Category, it.categoryId.text())) },
            slide.falling?.let { FigureUi("Сильнее всего снизилось", refs.categoryName(it.categoryId), listOf(moved(it.delta)), open(IosReportKind.Category, it.categoryId.text())) },
            slide.largest?.let { FigureUi("Больше всего ушло на", refs.categoryName(it.categoryId), listOf("${it.amount.text()}, ${percentText(it.share)}"), open(IosReportKind.Category, it.categoryId.text())) },
        ).ifEmpty { listOf(FigureUi("Категории", "Без заметных изменений")) }
        is ReviewSlide.Biggest -> {
            val flow = slide.flow
            val place = refs.payeeName(flow.payeeId) ?: flow.comment?.takeIf { it.isNotBlank() } ?: refs.categoryName(flow.categoryId)
            listOf(FigureUi("Крупнейшая трата", flow.amount.text(), listOfNotNull("$place, ${dayText(flow.date, data.today)}", slide.shareText), open(IosReportKind.Top)))
        }
        is ReviewSlide.Records -> slide.rows.map { row ->
            FigureUi(row.title, row.value, listOfNotNull(row.note), row.date?.let { open(IosReportKind.Day, it.toString()) })
        }
        is ReviewSlide.Empty -> listOf(FigureUi("Итоги", slide.text))
    }
}

private fun moved(delta: Delta): String = delta.diff.text(AmountSign.Explicit)

/** «−35 000 ֏ (−3 %) к 29 ноября». */
private fun DeltaValue.words(against: String?): String = when (this) {
    is DeltaValue.Change -> listOfNotNull(text, against).joinToString(" ")
    DeltaValue.Same -> "без изменений"
    DeltaValue.New -> "было 0"
}

@Composable
private fun SlideFigures(figures: List<FigureUi>) {
    val type = IosTheme.type
    figures.forEach { figure ->
        val open = figure.onClick
        Column(
            Modifier
                .fillMaxWidth()
                .then(if (open == null) Modifier else Modifier.clickable(interactionSource = null, indication = null, onClick = open))
                .clearAndSetSemantics {
                    contentDescription = (listOf(figure.label, figure.value) + figure.notes).joinToString(", ") { spokenAmount(it) }
                    if (open != null) {
                        role = Role.Button
                        onClick { open(); true }
                    }
                },
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            WordsText(figure.label, type.body, Color.White.copy(alpha = 0.85f))
            // A name may take two lines, a sum only gets smaller.
            if (figure.value.any(Char::isDigit) && figure.value.length < SUM_LENGTH) {
                FittedText(figure.value, if (figures.size > MANY) IosHeroStyle.Medium else IosHeroStyle.Large, Color.White)
            } else {
                WordsText(figure.value, IosHeroStyle.Medium, Color.White)
            }
            figure.notes.forEach { WordsText(it, type.subheadline.tabular(), Color.White.copy(alpha = 0.85f)) }
        }
    }
}

private const val SUM_LENGTH = 24
private const val MANY = 3
private val SlideHeight = 430.dp

/** The slides side by side, with the dots of the pages. */
@Composable
internal fun Slides(slides: List<@Composable () -> Unit>) {
    val state = rememberPagerState { slides.size }
    val scope = rememberCoroutineScope()
    val link = LocalScrollLink.current
    // The list stands still while a slide moves sideways.
    LaunchedEffect(state.isScrollInProgress) { link.onHold(state.isScrollInProgress) }
    DisposableEffect(link) { onDispose { link.onHold(false) } }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        HorizontalPager(state, contentPadding = PaddingValues(horizontal = IosMetrics.Margin), pageSpacing = 12.dp, verticalAlignment = Alignment.Top) { page ->
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(IosMetrics.Corner)).background(slideColors[page % slideColors.size]).heightIn(min = SlideHeight).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
            ) { slides[page]() }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            repeat(slides.size) { page ->
                val go = { scope.launch { state.animateScrollToPage(page) } }
                Box(
                    Modifier.size(28.dp, 44.dp).clickable(interactionSource = null, indication = null) { go() }.clearAndSetSemantics {
                        contentDescription = "Страница ${page + 1} из ${slides.size}"
                        role = Role.Button
                        selected = page == state.currentPage
                        onClick { go(); true }
                    },
                    contentAlignment = Alignment.Center,
                ) { Box(Modifier.size(8.dp).background(if (page == state.currentPage) IosTheme.colors.label else IosTheme.colors.tertiary, CircleShape)) }
            }
        }
    }
}
