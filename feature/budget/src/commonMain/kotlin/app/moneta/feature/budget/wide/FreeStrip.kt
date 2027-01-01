package app.moneta.feature.budget.wide

import androidx.compose.ui.text.TextStyle
import app.moneta.core.designsystem.content.freeLabel
import app.moneta.core.designsystem.content.freeColors
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.component.WideButton
import app.moneta.core.designsystem.component.WideButtonStyle
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.text.overspentTitle
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.money.sum
import app.moneta.feature.budget.state.AllocateBulk
import app.moneta.feature.budget.state.BudgetUiState
import app.moneta.feature.budget.state.rowsOf
import app.moneta.feature.budget.ui.minusOf
import app.moneta.feature.budget.ui.uncategorizedTitle
import kotlinx.datetime.minusMonth

/** «Свободно», the overspending and the two bulk actions; under them — what else waits in the month. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FreeStrip(
    state: BudgetUiState.Ready,
    coverRequester: FocusRequester,
    fillRequester: FocusRequester,
    canFill: Boolean,
    onOpenFree: () -> Unit,
    onOpenOverspent: () -> Unit,
    onCover: () -> Unit,
    onFill: () -> Unit,
    /** More is allocated than there is: to the first amount to take from. */
    onReduce: () -> Unit,
    onOpenUncategorized: () -> Unit,
    onOpenExpected: () -> Unit,
) {
    val colors = MonetaTheme.colors
    val roles = MonetaTheme.roles
    val free = state.free?.total ?: return
    val (container, content) = freeColors(free)
    val shape = RoundedCornerShape(12.dp)
    val button = RoundedCornerShape(6.dp)
    Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 10.dp)) {
        Row(
            Modifier.fillMaxWidth().clip(shape).background(container).padding(horizontal = 9.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.clip(button).clickable(role = Role.Button, onClick = onOpenFree).padding(horizontal = 5.dp, vertical = 2.dp)) {
                StripText(freeLabel(free), content, roles.small)
                Text(
                    withCurrencyGlyphs(formatAmount(free, AmountSign.Auto)),
                    style = roles.title.copy(fontSize = 24.sp, lineHeight = 32.sp, fontFeatureSettings = "tnum"),
                    color = content,
                    maxLines = 1,
                )
            }
            if (state.overspent.isNotEmpty()) {
                val total = state.overspent.map { minusOf(it, state.mainCurrency) }.sum(state.mainCurrency)
                Column(Modifier.clip(button).clickable(role = Role.Button, onClick = onOpenOverspent).padding(horizontal = 5.dp, vertical = 2.dp)) {
                    StripText(overspentTitle(state.overspent.size, total), content, roles.body.copy(fontWeight = FontWeight.SemiBold))
                }
            }
            Spacer(Modifier.weight(1f))
            if (state.overspent.isNotEmpty()) {
                WideButton("Покрыть", onCover, Modifier.focusRequester(coverRequester))
            }
            if (free.amountMinor < 0) {
                WideButton("Уменьшить суммы", onReduce, style = WideButtonStyle.Outlined)
            } else {
                WideButton(
                    "Пустые как в ${RuDates.prepositional(state.month.minusMonth())}",
                    onFill,
                    Modifier.focusRequester(fillRequester),
                    style = WideButtonStyle.Outlined,
                    enabled = canFill,
                )
            }
        }
        val uncategorized = state.uncategorized
        val expected = state.expected
        if (uncategorized != null || expected != null) {
            FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (uncategorized != null) {
                    StripLink(uncategorizedTitle(uncategorized), colors.primary, onOpenUncategorized)
                }
                if (expected != null) {
                    StripLink(
                        "Ожидается до конца месяца: ${formatAmount(expected.total, AmountSign.Plus)}",
                        MonetaTheme.extendedColors.planned,
                        onOpenExpected,
                    )
                }
            }
        }
    }
}

/** Whether «Пустые как в …» has anything to fill. */
internal fun canFillAsLastMonth(state: BudgetUiState.Ready): Boolean =
    !AllocateBulk.lastMonth(rowsOf(state), state.mainCurrency).isEmpty

@Composable
private fun StripText(text: String, color: Color, style: TextStyle) {
    Text(withCurrencyGlyphs(text), style = style.copy(fontFeatureSettings = "tnum"), color = color)
}

@Composable
private fun StripLink(text: String, color: Color, onClick: () -> Unit) {
    Text(
        withCurrencyGlyphs(text),
        Modifier.clip(RoundedCornerShape(6.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 4.dp, vertical = 3.dp),
        style = MonetaTheme.roles.body.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
        color = color,
        maxLines = 1,
    )
}
