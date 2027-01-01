package app.moneta.feature.budget.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.moneta.core.designsystem.component.EnvelopeRow
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.sum
import app.moneta.feature.budget.state.BudgetUiState

/** The envelopes below zero; [onOpen] of a row leads to covering it. */
@Composable
internal fun OverspentSheet(
    state: BudgetUiState.Ready,
    onOpen: (CategoryId) -> Unit,
    onCoverAll: () -> Unit,
    /** `false` in the card of a wide window, which has a header of its own. */
    showTitle: Boolean = true,
) {
    val total = state.overspent.map { minusOf(it, state.mainCurrency) }.sum(state.mainCurrency)
    SheetList(inSheet = showTitle, rememberLazyListState()) {
        if (showTitle) item { SheetHead(overspentTitle(total)) }
        item {
            Text(
                overspentHint(state.month),
                style = MonetaTheme.roles.small,
                color = MonetaTheme.colors.onSurfaceVariant,
                modifier = Modifier.padding(start = Spacing.space4, end = Spacing.space4, bottom = Spacing.space2),
            )
        }
        items(state.overspent, key = { it.categoryId.value.toString() }) { envelope ->
            EnvelopeRow(overspentData(envelope, state.month), onClick = { onOpen(envelope.categoryId) })
        }
        item {
            MtButton(
                coverAllText(total),
                onCoverAll,
                icon = "input",
                modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.space4, vertical = Spacing.space3),
            )
        }
    }
}
