package app.moneta.feature.budget.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.moneta.core.designsystem.component.BreakdownSheet
import app.moneta.core.designsystem.component.EnvelopeRow
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.text.overspentTitle as sharedOverspentTitle
import app.moneta.core.designsystem.text.uncategorizedTitle
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum
import app.moneta.feature.budget.state.BudgetUiState
import app.moneta.feature.budget.state.EnvelopeRole
import app.moneta.feature.budget.state.EnvelopeUi
import app.moneta.feature.budget.state.UncategorizedUi
import kotlinx.datetime.plusMonth

internal const val UNCATEGORIZED_HINT = "разберите, чтобы трата ушла в свой конверт"

/** The minus of [envelope], positive. */
internal fun minusOf(envelope: EnvelopeUi, currency: CurrencyCode): Money =
    Money(maxOf(0L, -(envelope.available?.total?.amountMinor ?: 0L)), currency)

/** The parent's own money is named as on the move sheet: «Жильё · свои деньги». */
internal fun overspentName(envelope: EnvelopeUi): String =
    if (envelope.role == EnvelopeRole.Pool) "${envelope.name} · свои деньги" else envelope.name

/** «Перерасход · 2 конверта · 3 120 ֏». */
internal fun overspentTitle(overspent: List<EnvelopeUi>, currency: CurrencyCode): String {
    val total = overspent.map { minusOf(it, currency) }.sum(currency)
    return sharedOverspentTitle(overspent.size, total)
}

/** One envelope: what to do with it; several: their names. */
internal fun overspentSubtitle(overspent: List<EnvelopeUi>): String =
    overspent.singleOrNull()?.let { "${overspentName(it)} — покройте из Свободных или другого конверта" }
        ?: overspent.joinToString(", ") { overspentName(it) }

internal fun uncategorizedTitle(uncategorized: UncategorizedUi): String =
    uncategorizedTitle(uncategorized.count, uncategorized.total)

/** The envelopes below zero; a row opens the envelope's sheet, where it is covered. */
@Composable
internal fun OverspentSheet(
    state: BudgetUiState.Ready,
    onOpen: (CategoryId) -> Unit,
    onCoverAll: () -> Unit,
    /** `false` in the card of a wide window, which has a header of its own. */
    showTitle: Boolean = true,
) {
    val colors = MonetaTheme.colors
    val currency = state.mainCurrency
    val total = state.overspent.map { minusOf(it, currency) }.sum(currency)
    val content: @Composable ColumnScope.() -> Unit = {
        if (showTitle) Text(
            withCurrencyGlyphs("Перерасход · ${formatAmount(total, AmountSign.None)}"),
            style = MonetaTheme.typography.titleMedium,
            color = colors.onSurface,
            modifier = Modifier.padding(horizontal = Spacing.space4),
        )
        Text(
            "Конверты в минусе в ${RuDates.prepositional(state.month)}. Не покроете до конца месяца — минус спишется из " +
                "Свободных ${RuDates.genitive(state.month.plusMonth())}.",
            style = MonetaTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space1, bottom = Spacing.space2),
        )
        state.overspent.forEach { envelope ->
            val available = envelope.available?.total ?: Money.zero(currency)
            EnvelopeRow(
                name = overspentName(envelope),
                icon = envelope.visual.icon,
                color = envelope.visual.color,
                caption = envelope.groupName.takeIf { envelope.role == EnvelopeRole.Child }
                    ?: envelopeCaptionVariants(envelope).first(),
                available = available,
                onClick = { onOpen(envelope.categoryId) },
            )
        }
        MtButton(
            "Покрыть все",
            onCoverAll,
            icon = "input",
            modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.space4, vertical = Spacing.space3),
        )
    }
    val scroll = Modifier.verticalScroll(rememberScrollState())
    // The card has its header above: the room a sheet keeps at its top would be a gap there.
    if (showTitle) BreakdownSheet(scroll, content) else Column(scroll.fillMaxWidth().padding(bottom = Spacing.space4), content = content)
}
