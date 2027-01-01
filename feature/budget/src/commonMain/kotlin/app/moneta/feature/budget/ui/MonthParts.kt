package app.moneta.feature.budget.ui

import androidx.compose.foundation.layout.padding
import app.moneta.core.designsystem.theme.MtShapes
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.feature.budget.state.ExpectedIncomeUi

/** The line of the incomes still to come under the free money; no touch and no margins. */
@Composable
internal fun ExpectedRowContent(
    expected: ExpectedIncomeUi,
    stacked: Boolean,
    modifier: Modifier = Modifier,
    chevron: Color = MonetaTheme.colors.onSurfaceVariant,
) {
    val colors = MonetaTheme.colors
    val roles = MonetaTheme.roles
    val planned = MonetaTheme.extendedColors.planned
    val amount = withCurrencyGlyphs(formatAmount(expected.total, AmountSign.Plus))
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
            MtIcon(MtIcons.PLANNED, size = 20.dp, tint = planned)
        }
        Column(Modifier.weight(1f)) {
            Text(EXPECTED_TITLE, style = roles.body, color = colors.onSurface)
            Text(withCurrencyGlyphs(expectedSubline(expected)), style = roles.sub, color = colors.onSurfaceVariant)
            if (stacked) Text(amount, style = roles.amount, color = planned)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!stacked) Text(amount, style = roles.amount, color = planned, maxLines = 1, softWrap = false)
            MtIcon("chevron_right", size = 20.dp, tint = chevron)
        }
    }
}

/**
 * The totals of the month, a label and its sum each: three columns at the edges and in the middle, their texts made
 * smaller all together when a sum does not fit its column; [stacked] — one under another, «label … sum».
 */
@Composable
internal fun MonthTotals(totals: List<Pair<String, String>>, stacked: Boolean, modifier: Modifier = Modifier) {
    val colors = MonetaTheme.colors
    val roles = MonetaTheme.roles
    val label = roles.sub
    val sum = roles.body.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")
    if (stacked) {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.space1)) {
            totals.forEach { (title, amount) ->
                Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(Spacing.space3)) {
                    Text(title, style = label, color = colors.onSurfaceVariant)
                    BasicText(
                        withCurrencyGlyphs(amount),
                        Modifier.weight(1f),
                        style = sum.copy(color = colors.onSurface, textAlign = TextAlign.End),
                        maxLines = 1,
                        softWrap = false,
                        autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = sum.fontSize, stepSize = 0.5.sp),
                    )
                }
            }
        }
        return
    }
    val measurer = rememberTextMeasurer()
    val labels = totals.map { withCurrencyGlyphs(it.first) }
    val amounts = totals.map { withCurrencyGlyphs(it.second) }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val room = with(LocalDensity.current) { ((maxWidth - Spacing.space2 * (totals.size - 1)) / totals.size).toPx() }
        // The columns are of one size: the longest text decides it.
        fun fitted(texts: List<AnnotatedString>, style: TextStyle): TextStyle {
            val widest = texts.maxOf { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width }
            return if (widest > room) style.copy(fontSize = style.fontSize * (room * 0.98f / widest)) else style
        }
        val titles = remember(totals, label, room) { fitted(labels, label) }
        val sums = remember(totals, sum, room) { fitted(amounts, sum) }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2)) {
            totals.forEachIndexed { index, (title, amount) ->
                val side = when (index) {
                    0 -> Alignment.Start
                    totals.lastIndex -> Alignment.End
                    else -> Alignment.CenterHorizontally
                }
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, horizontalAlignment = side) {
                    Text(title, style = titles, color = colors.onSurfaceVariant, maxLines = 1, softWrap = false)
                    Text(withCurrencyGlyphs(amount), style = sums, color = colors.onSurface, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

/** Grey information plate over the month. */
@Composable
internal fun InfoPlate(text: String) {
    val colors = MonetaTheme.colors
    Row(
        Modifier.fillMaxWidth().clip(MtShapes.md).background(colors.surfaceContainerHigh).padding(Spacing.space3),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
    ) {
        MtIcon("info", size = 18.dp, tint = colors.onSurfaceVariant)
        Text(withCurrencyGlyphs(text), Modifier.weight(1f), style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}
