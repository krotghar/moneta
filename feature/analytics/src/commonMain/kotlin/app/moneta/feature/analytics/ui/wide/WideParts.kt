package app.moneta.feature.analytics.ui.wide

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.moneta.core.analytics.AnalyticsWarning
import app.moneta.core.analytics.report.TopKind
import app.moneta.core.designsystem.component.CategoryAvatar
import app.moneta.core.designsystem.component.RowAvatar
import app.moneta.core.designsystem.component.denseHeight
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.money.CurrencyCode
import app.moneta.feature.analytics.state.AnalyticsRefs
import app.moneta.feature.analytics.state.ReportData
import app.moneta.feature.analytics.state.ReportState
import app.moneta.feature.analytics.state.ReportViewModel
import app.moneta.feature.analytics.state.RuMonths
import app.moneta.feature.analytics.ui.NumberText
import app.moneta.feature.analytics.ui.dayText
import app.moneta.feature.analytics.ui.namesWithRest
import kotlinx.datetime.LocalDate

internal val WideSide = 18.dp
internal val CardGap = 14.dp

/** The computed report of [viewModel]; nothing while it is being computed: the frame around says so. */
@Composable
internal fun <P, T> WideReady(viewModel: ReportViewModel<P, T>, content: @Composable (ReportData<T>) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    (state as? ReportState.Ready)?.let { content(it.data) }
}

/** A scrolled column of cards. */
@Composable
internal fun WideScroll(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = WideSide, end = WideSide, bottom = WideSide),
        verticalArrangement = Arrangement.spacedBy(CardGap),
        content = content,
    )
}

@Composable
internal fun WideCard(
    title: String?,
    modifier: Modifier = Modifier,
    note: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MonetaTheme.colors
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surfaceContainerLow)
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 14.dp),
    ) {
        if (title != null) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    title,
                    style = MonetaTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.onSurface,
                    maxLines = 1,
                )
                WideNote(note.orEmpty(), Modifier.weight(1f), maxLines = 1)
                trailing?.invoke()
            }
        }
        content()
    }
}

@Composable
internal fun WideNote(text: String, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE, color: Color = MonetaTheme.colors.onSurfaceVariant) {
    Text(
        withCurrencyGlyphs(text),
        modifier,
        style = MonetaTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp, fontFeatureSettings = "tnum"),
        color = color,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

/** The one figure of a card. */
@Composable
internal fun WideFigure(text: String) =
    NumberText(text, style = MonetaTheme.typography.headlineMedium.copy(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold))

/** A line that opens something: an icon or an avatar, a name, a figure at the right. */
@Composable
internal fun WideLine(
    text: String,
    value: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    avatar: RowAvatar? = null,
    icon: String? = null,
    note: String? = null,
    selected: Boolean = false,
    valueColor: Color = MonetaTheme.colors.onSurface,
) {
    val colors = MonetaTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .height(denseHeight(32.dp))
            .clip(MtShapes.sm)
            .background(if (selected) colors.secondaryContainer else Color.Transparent)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (avatar != null) CategoryAvatar(avatar.icon, avatar.color, size = 22.dp, iconSize = 14.dp)
        if (icon != null) MtIcon(icon, size = 18.dp, tint = colors.onSurfaceVariant)
        GridText(text, Modifier.weight(1f))
        if (note != null) WideNote(note, maxLines = 1)
        GridText(value, color = valueColor)
    }
}

@Composable
internal fun WideEmpty(icon: String, title: String, text: String, modifier: Modifier = Modifier, actions: (@Composable () -> Unit)? = null) {
    val colors = MonetaTheme.colors
    Column(
        modifier.fillMaxWidth().padding(top = 72.dp, start = 24.dp, end = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MtIcon(icon, size = 40.dp, tint = colors.onSurfaceVariant)
        Text(title, style = MonetaTheme.typography.titleMedium, color = colors.onSurface, textAlign = TextAlign.Center)
        Text(
            withCurrencyGlyphs(text),
            Modifier.widthIn(max = 420.dp),
            style = MonetaTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (actions != null) Box(Modifier.padding(top = 8.dp)) { actions() }
    }
}

/** The switch of a few choices: 34 high, as wide as its words, scrolled when there is no room. */
@Composable
internal fun WideTabs(options: List<String>, selected: Int?, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, tight: Boolean = false) {
    val colors = MonetaTheme.colors
    Row(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(colors.surfaceContainerHigh)
            .horizontalScroll(rememberScrollState())
            .padding(2.dp)
            .height(denseHeight(30.dp))
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEachIndexed { index, label ->
            val on = index == selected
            val view = remember { BringIntoViewRequester() }
            LaunchedEffect(on) { if (on) view.bringIntoView() }
            Box(
                Modifier
                    .bringIntoViewRequester(view)
                    .fillMaxHeight()
                    .clip(MtShapes.sm)
                    .background(if (on) colors.surface else Color.Transparent)
                    .selectable(on, role = Role.Tab) { onSelect(index) }
                    .padding(horizontal = if (tight) 6.dp else 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = MonetaTheme.typography.labelLarge.copy(fontSize = if (tight) 13.sp else 13.5.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal),
                    color = colors.onSurface,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/** The row over a table: a choice, chips and what the table counts. */
@Composable
internal fun WideFilters(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = WideSide, end = WideSide, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

/** A bar of [fraction] of the width. */
@Composable
internal fun ShareStrip(fraction: Float, color: Color = MonetaTheme.extendedColors.chartExpense, height: Dp = 8.dp) {
    Box(
        Modifier
            .fillMaxWidth(fraction.coerceIn(0.01f, 1f))
            .height(height)
            .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp))
            .background(color),
    )
}

@Composable
internal fun kindColor(kind: TopKind): Color =
    if (kind == TopKind.INCOMES) MonetaTheme.extendedColors.chartIncome else MonetaTheme.extendedColors.chartExpense

private const val SHOWN_RATE_PLACES = 3

/**
 * What is missing and what it does to the figures: «Нет курса $ на 30 сентября — «Карта USD» в отчёт не вошла». One line
 * per currency; the dates of the operations and the names of the accounts, the first few.
 */
internal fun missingRateLines(warnings: List<AnalyticsWarning>, refs: AnalyticsRefs, today: LocalDate, sign: (CurrencyCode) -> String): List<String> =
    warnings.groupBy { it.currency }.flatMap { (currency, all) ->
        val operations = all.filterIsInstance<AnalyticsWarning.MissingRate>()
        val balances = all.filterIsInstance<AnalyticsWarning.MissingBalanceRate>()
        listOfNotNull(
            operations.takeIf { it.isNotEmpty() }?.let { list ->
                val dates = namesWithRest(list.map { it.date }.distinct().sorted().map { dayText(it, today) }, SHOWN_RATE_PLACES)
                "Нет курса ${sign(currency)} на $dates: ${notCounted(list.size)}"
            },
            balances.takeIf { it.isNotEmpty() }?.let { list ->
                val dates = namesWithRest(list.map { it.date }.distinct().sorted().map { dayText(it, today) }, SHOWN_RATE_PLACES)
                val names = namesWithRest(list.map { it.accountId }.distinct().map { "«${refs.accountName(it) ?: "Счёт"}»" }, SHOWN_RATE_PLACES)
                "Нет курса ${sign(currency)} на $dates: без остатка $names"
            },
        )
    }

private fun notCounted(count: Int): String =
    if (count == 1) "одна операция в отчёт не вошла" else "операций не вошло в отчёт — $count"

/** The figures lack something: said over the report in words, with the way to put it right. */
@Composable
internal fun WideRatePlate(lines: List<String>, onOpenRates: () -> Unit, modifier: Modifier = Modifier) {
    if (lines.isEmpty()) return
    val colors = MonetaTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .clip(MtShapes.md)
            .border(1.dp, colors.outlineVariant, MtShapes.md)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon("currency_exchange", size = 18.dp, tint = colors.onSurfaceVariant)
        Column(Modifier.weight(1f)) { lines.forEach { WideNote(it, color = colors.onSurface) } }
        WideLink("Курсы", onOpenRates)
    }
}

@Composable
internal fun WideLink(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.clip(MtShapes.xs).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 6.dp, vertical = 4.dp),
        style = MonetaTheme.typography.labelLarge.copy(fontSize = 13.sp),
        color = MonetaTheme.colors.primary,
        maxLines = 1,
    )
}

/** «ноябрь» or, for another period, its label. */
internal fun monthColumnTitle(month: kotlinx.datetime.YearMonth, today: LocalDate): String =
    if (month.year == today.year) RuMonths.lowerNominative(month) else "${RuMonths.short(month)} ${month.year}"
