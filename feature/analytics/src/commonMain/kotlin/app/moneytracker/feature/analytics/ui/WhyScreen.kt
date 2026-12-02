package app.moneytracker.feature.analytics.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.moneytracker.core.analytics.AnalyticsFlowFilter
import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.analytics.FlowType
import app.moneytracker.core.analytics.PeriodClip
import app.moneytracker.core.analytics.flows
import app.moneytracker.core.analytics.report.ComparisonBase
import app.moneytracker.core.analytics.report.PayeeDelta
import app.moneytracker.core.analytics.report.SubcategoryShare
import app.moneytracker.core.analytics.report.WhyReport
import app.moneytracker.core.analytics.report.why
import app.moneytracker.core.designsystem.component.CategoryAvatar
import app.moneytracker.core.designsystem.format.AmountSign
import app.moneytracker.core.designsystem.format.ruPlural
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.withCurrencyGlyphs
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.payee.PayeeId
import app.moneytracker.core.navigation.AnalyticsOpsRoute
import app.moneytracker.core.navigation.AnalyticsWhyRoute
import app.moneytracker.feature.analytics.navigation.ReportNav
import app.moneytracker.feature.analytics.navigation.reportViewModel
import app.moneytracker.feature.analytics.state.ReportData
import app.moneytracker.feature.analytics.state.RuMonths
import app.moneytracker.feature.analytics.state.label
import kotlin.math.roundToInt
import kotlin.uuid.Uuid

/** The report and how many operations each payee has now (for «2 раза»). */
internal class WhyData(val report: WhyReport?, val payeeCounts: Map<PayeeId, Int>)

@Composable
internal fun WhyScreen(route: AnalyticsWhyRoute, nav: ReportNav) {
    val categoryId = CategoryId(Uuid.parse(route.categoryId))
    val base = ComparisonBase.valueOf(route.base)
    val viewModel = reportViewModel("why-${route.categoryId}-${route.base}", Unit) { book, period, _ ->
        val report = book.why(categoryId, period, base)
        val counts = report?.payees?.associate { payee ->
            payee.payeeId to book.flows(AnalyticsFlowFilter(period, categoryId = categoryId, payeeId = payee.payeeId)).flows
                .count { it.type == FlowType.EXPENSE }
        }.orEmpty()
        WhyData(report, counts)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    ReportScaffold(
        title = "Почему выросло",
        state = state,
        onBack = nav.back,
        onPeriodChange = null,
        verticalSpacing = 12.dp,
    ) { data ->
        val report = data.report.report
        if (report == null) {
            item(key = "short") {
                CenteredNote(
                    icon = "history",
                    title = "Мало истории",
                    text = "Чтобы понять, почему выросли расходы на «${data.refs.categoryName(categoryId)}», нужно сравнить с " +
                        "прошлыми месяцами — их пока нет в истории.",
                )
            }
            return@ReportScaffold
        }
        val open = { payee: PayeeId?, category: CategoryId, sub: Boolean ->
            nav.open(
                AnalyticsOpsRoute(
                    categoryId = category.value.toString(),
                    includeSubcategories = sub,
                    payeeId = payee?.value?.toString(),
                ),
            )
        }
        item(key = "head") { WhyHeader(report, data) }
        item(key = "bars") { WhyBars(report, data.period) }
        item(key = "freq") { FrequencySection(report) }
        if (report.subcategories.size > 1 || report.subcategories.any { !it.isParentItself }) {
            item(key = "subs") {
                ReportSection("По подкатегориям") {
                    report.subcategories.forEach { sub ->
                        SubcategoryLine(sub, data) { open(null, sub.categoryId, false) }
                    }
                }
            }
        }
        if (report.payees.isNotEmpty() || report.operationCount > 0) {
            item(key = "payees") {
                ReportSection("Где тратили") {
                    report.payees.take(MAX_PAYEES).forEach { payee ->
                        PayeeLine(payee, data.report.payeeCounts[payee.payeeId] ?: 0, data) { open(payee.payeeId, categoryId, true) }
                    }
                    Text(
                        "Получатель указан у ${report.operationsWithPayee} ${ruPlural(report.operationsWithPayee, "операции", "операций", "операций")} " +
                            "из ${report.operationCount}.",
                        style = MoneyTrackerTheme.typography.bodySmall,
                        color = MoneyTrackerTheme.colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private const val MAX_PAYEES = 6

/** «Кафе · ноябрь по 18-е». */
private fun whyCaption(name: String, clip: PeriodClip): String {
    val period = clip.period
    val what = if (period is AnalyticsPeriod.Month) {
        RuMonths.lowerNominative(period.month) + if (clip.isPartial) " по ${clip.through.day}-е" else ""
    } else {
        period.label()
    }
    return "$name · $what"
}

/** «обычно к 18-му (авг – окт)», «к 18 октября», «ноябрь 2025»… — the first bar's caption. */
internal fun whyBaseCaption(base: ComparisonBase, clip: PeriodClip): String {
    val label = baseLabel(base, clip)
    val lowered = label.replaceFirstChar { it.lowercase() }
    val months = averageMonths(clip.period, short = true)
    return if (base == ComparisonBase.AVERAGE_3 && months != null) "$lowered ($months)" else lowered
}

@Composable
private fun WhyHeader(report: WhyReport, data: ReportData<WhyData>) {
    val colors = MoneyTrackerTheme.colors
    val avatar = data.refs.avatar(report.categoryId)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        CategoryAvatar(avatar.icon, avatar.color)
        Column {
            Text(
                whyCaption(data.refs.categoryName(report.categoryId), report.clip),
                style = MoneyTrackerTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                maxLines = 1,
            )
            val diff = report.delta.diff
            Text(
                buildAnnotatedString {
                    append(withCurrencyGlyphs(diff.text(AmountSign.Explicit)))
                    withStyle(SpanStyle(fontSize = MoneyTrackerTheme.typography.bodyMedium.fontSize, color = colors.onSurfaceVariant, fontWeight = FontWeight.Normal)) {
                        append(" ${whyDeltaSuffix(report.base, report.clip.period)}")
                    }
                },
                style = MoneyTrackerTheme.amountTypography.large,
                color = colors.onSurface,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

private val BarShape = RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)

@Composable
private fun WhyBars(report: WhyReport, period: AnalyticsPeriod) {
    val colors = MoneyTrackerTheme.colors
    val base = report.delta.base.amountMinor
    val current = report.delta.current.amountMinor
    val max = maxOf(base, current, 1L).toFloat()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BarCaption(whyBaseCaption(report.base, report.clip), report.delta.base.text(), colors.onSurfaceVariant)
        Bar(base / max, colors.onSurfaceVariant, alpha = 0.45f)
        Bar(current / max, MoneyTrackerTheme.extendedColors.chartExpense)
        val now = (period as? AnalyticsPeriod.Month)?.let { RuMonths.lowerNominative(it.month) } ?: "сейчас"
        BarCaption(now, report.delta.current.text(), colors.onSurface)
    }
}

@Composable
private fun BarCaption(label: String, amount: String, amountColor: Color) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MoneyTrackerTheme.typography.bodySmall, color = MoneyTrackerTheme.colors.onSurfaceVariant, maxLines = 1)
        NumberText(amount, style = MoneyTrackerTheme.typography.bodySmall, color = amountColor)
    }
}

@Composable
private fun Bar(fraction: Float, color: Color, alpha: Float = 1f) {
    Box(Modifier.fillMaxWidth().height(10.dp).clip(BarShape).background(MoneyTrackerTheme.colors.surfaceContainerHighest)) {
        if (fraction > 0f) {
            Box(Modifier.fillMaxWidth(fraction.coerceIn(0.01f, 1f)).fillMaxHeight().clip(BarShape).alpha(alpha).background(color))
        }
    }
}

@Composable
private fun FrequencySection(report: WhyReport) {
    val colors = MoneyTrackerTheme.colors
    val typography = MoneyTrackerTheme.typography
    ReportSection("Чаще или дороже", spacing = 8.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FrequencyRow("", "обычно", "сейчас", header = true)
            FrequencyRow("Операций", countText(report.countBase), "${report.countCurrent}")
            FrequencyRow("Средний чек", report.ticketBase?.number() ?: "—", report.ticketCurrent?.number() ?: "—")
        }
        val verdict = whyVerdict(report.frequencyEffect, report.ticketEffect, (report.countCurrent - report.countBase).roundToInt())
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MtIcon("lightbulb", size = 16.dp, tint = colors.onSurface)
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = colors.onSurface, fontWeight = FontWeight.SemiBold)) { append(verdict.head) }
                    append(" ")
                    append(withCurrencyGlyphs(verdict.text))
                },
                style = typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

/** «10», «10,3» for an average of the base. */
private fun countText(value: Double): String {
    val rounded = (value * 10).roundToInt()
    return if (rounded % 10 == 0) "${rounded / 10}" else oneDecimal(value)
}

@Composable
private fun FrequencyRow(label: String, usual: String, now: String, header: Boolean = false) {
    val colors = MoneyTrackerTheme.colors
    val typography = MoneyTrackerTheme.typography
    val cellStyle = if (header) typography.bodySmall else typography.bodyMedium
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(label, style = typography.bodyMedium, color = colors.onSurface, modifier = Modifier.weight(1f), maxLines = 1)
        NumberText(usual, modifier = Modifier.width(64.dp), style = cellStyle.copy(textAlign = TextAlign.End), color = colors.onSurfaceVariant)
        NumberText(
            now,
            modifier = Modifier.width(64.dp),
            style = cellStyle.copy(textAlign = TextAlign.End),
            color = if (header) colors.onSurfaceVariant else colors.onSurface,
            bold = !header,
        )
    }
}

@Composable
private fun DrillRow(onClick: () -> Unit, delta: String, content: @Composable () -> Unit) {
    val colors = MoneyTrackerTheme.colors
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) { content() }
        NumberText(delta, style = MoneyTrackerTheme.typography.bodyMedium, bold = true)
        MtIcon("chevron_right", size = 20.dp, tint = colors.onSurfaceVariant)
    }
}

@Composable
private fun SubcategoryLine(sub: SubcategoryShare, data: ReportData<WhyData>, onClick: () -> Unit) {
    val colors = MoneyTrackerTheme.colors
    val name = if (sub.isParentItself) "Без подкатегории" else data.refs.categoryName(sub.categoryId)
    val delta = sub.delta
    val cmp = if (delta != null) "${delta.base.number(AmountSign.Auto)} → ${delta.current.number(AmountSign.Auto)}" else sub.amount.number(AmountSign.Auto)
    val deltaText = when {
        delta == null -> ""
        delta.isNew -> "новая"
        else -> delta.diff.number(AmountSign.Explicit)
    }
    DrillRow(onClick, deltaText) {
        Text(
            buildAnnotatedString {
                append(name)
                append(" ")
                withStyle(SpanStyle(fontSize = MoneyTrackerTheme.typography.bodySmall.fontSize, color = colors.onSurfaceVariant)) { append(withCurrencyGlyphs(cmp)) }
            },
            style = MoneyTrackerTheme.typography.bodyMedium,
            color = colors.onSurface,
        )
    }
}

@Composable
private fun PayeeLine(payee: PayeeDelta, count: Int, data: ReportData<WhyData>, onClick: () -> Unit) {
    val colors = MoneyTrackerTheme.colors
    val name = data.refs.payeeName(payee.payeeId) ?: "Без названия"
    DrillRow(onClick, payee.delta.diff.number(AmountSign.Explicit)) {
        Column {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(name, style = MoneyTrackerTheme.typography.bodyMedium, color = colors.onSurface, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                if (payee.delta.isNew) MarkLabel("новое место")
            }
            if (count > 0) Text(timesText(count), style = MoneyTrackerTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}
