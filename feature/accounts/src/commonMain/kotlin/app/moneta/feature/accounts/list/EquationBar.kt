package app.moneta.feature.accounts.list

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.currencySymbol
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import app.moneta.feature.accounts.logic.AccountsSummary
import app.moneta.feature.accounts.logic.GAP_EXPLANATION
import app.moneta.feature.accounts.logic.gapLine
import kotlin.math.abs
import kotlin.math.pow

private const val IN_ENVELOPES = "в конвертах"
private const val FREE = "свободно"
private const val UNCATEGORIZED = "без категории"
private const val WITH_HIDDEN = "вместе со скрытыми"

/** One term of the equation after the left side; [value] is not negative where [sign] says «−». */
internal data class EquationTerm(val sign: String, val label: String, val value: Money)

/** [total] = the terms added up; [withHidden] — it holds more than the budget accounts listed. */
internal data class EquationUi(val total: Money, val withHidden: Boolean, val terms: List<EquationTerm>)

internal fun equationUi(summary: AccountsSummary): EquationUi {
    val listed = summary.inBudget.total
    val equation = summary.budget ?: return EquationUi(listed, false, emptyList())
    // A budget account without a rate: the sum of envelopes and «Свободно» is then not the money of the accounts.
    val unknown = (summary.inBudget.items + summary.hidden.filter { !it.offBudgetLabel })
        .any { it.balance.currency != listed.currency && it.converted == null && it.balance.amountMinor != 0L }
    val sum = equation.inEnvelopes + equation.free + (equation.gap ?: Money.zero(listed.currency))
    val unit = 10.0.pow(CurrencyMinorUnits.of(listed.currency)).toLong()
    val withHidden = !unknown && abs(sum.amountMinor - listed.amountMinor) >= unit
    val inEnvelopes = equation.inEnvelopes - equation.uncategorized
    val free = equation.free
    val uncategorized = equation.uncategorized
    val terms = listOfNotNull(
        EquationTerm("=", IN_ENVELOPES, inEnvelopes),
        if (free.amountMinor < 0) EquationTerm("−", FREE, -free) else EquationTerm("+", FREE, free),
        when {
            uncategorized.amountMinor < 0 -> EquationTerm("−", UNCATEGORIZED, -uncategorized)
            uncategorized.amountMinor > 0 -> EquationTerm("+", UNCATEGORIZED, uncategorized)
            else -> null
        },
    )
    return EquationUi(if (withHidden) sum else listed, withHidden, terms)
}

/** «Деньги бюджета = в конвертах + свободно − без категории» over the table. */
@Composable
internal fun EquationBar(
    state: AccountsUiState.Content,
    onOpenBudget: () -> Unit,
    onOpenUncategorized: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MonetaTheme.colors
    val summary = state.summary
    val ui = equationUi(summary)
    var explained by rememberSaveable { mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val label = if (ui.withHidden) "$BUDGET_MONEY_TITLE · $WITH_HIDDEN" else BUDGET_MONEY_TITLE
            Term(label, formatAmount(ui.total, AmountSign.Auto), FontWeight.SemiBold)
            ui.terms.forEach { term ->
                // The sign keeps with its number when the line wraps.
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
                    Text(
                        term.sign,
                        style = MonetaTheme.typography.titleLarge,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 2.dp),
                    )
                    Term(
                        term.label,
                        formatAmount(term.value, AmountSign.Auto).substringBeforeLast('\u00A0'),
                        FontWeight.Medium,
                        if (term.label == UNCATEGORIZED) onOpenUncategorized else onOpenBudget,
                    )
                }
            }
        }
        settledGap(summary.budget?.gap)?.let { gap ->
            val warn = MonetaTheme.extendedColors.budgetWarn
            Row(
                Modifier.clip(MtShapes.sm).clickable(role = Role.Button, onClickLabel = "Почему") { explained = !explained }
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MtIcon("warning", size = 16.dp, tint = warn)
                Text(withCurrencyGlyphs(gapLine(gap)), style = MonetaTheme.typography.bodySmall, color = warn)
            }
            if (explained) {
                GAP_EXPLANATION.forEach {
                    Text(it, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant, modifier = Modifier.widthIn(max = 640.dp))
                }
            }
        }
        if (!state.mainCurrencyChosen) {
            Caption("Основная валюта не выбрана — итог в ${currencySymbol(state.mainCurrency)}", colors.onSurfaceVariant)
        }
        missingRatesText(summary)?.let { Caption(it, MonetaTheme.extendedColors.budgetWarn) }
    }
}

@Composable
private fun Caption(text: String, color: Color) {
    Text(withCurrencyGlyphs(text), style = MonetaTheme.typography.bodySmall, color = color)
}

@Composable
private fun Term(label: String, value: String, weight: FontWeight, onClick: (() -> Unit)? = null) {
    val colors = MonetaTheme.colors
    val click = if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier
    Column(Modifier.clip(MtShapes.sm).then(click).padding(horizontal = 2.dp)) {
        Text(label, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1)
        Text(
            withCurrencyGlyphs(value),
            style = MonetaTheme.typography.titleLarge.copy(fontSize = 20.sp, fontWeight = weight, fontFeatureSettings = "tnum"),
            color = colors.onSurface,
            maxLines = 1,
        )
    }
}
