package app.moneta.feature.operations.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.ios.IosMetrics
import app.moneta.core.designsystem.ios.IosText
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.LinkedColumn
import app.moneta.core.designsystem.ios.MenuAnchor
import app.moneta.core.designsystem.ios.MenuChoice
import app.moneta.core.designsystem.ios.NativeSegments
import app.moneta.core.designsystem.ios.ScrollLink
import app.moneta.core.model.account.goal.SavingsGoalId
import app.moneta.feature.operations.entry.EntryUiState
import app.moneta.feature.operations.entry.EntryViewModel
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.entry.logic.EntryKind
import app.moneta.feature.operations.entry.logic.GoalRowUi
import kotlinx.coroutines.flow.map

private val kinds = listOf("Расход", "Доход", "Перевод")

/** The content, the order and the density are those of the Android entry; the whole form of a usual operation stands over the keypad. */
@Composable
internal fun EntryForm(link: ScrollLink, state: EntryUiState.Ready, model: EntryViewModel, onStep: (EntryStep) -> Unit) {
    LinkedColumn(link) {
        Column(Modifier.padding(bottom = FormGap)) {
            if (state.post == null) {
                NativeSegments(kinds, state.kindIndex, { model.setKind(EntryKind.entries[it]) }, Modifier.padding(horizontal = IosMetrics.Margin))
            }
            AmountCards(state, model)
            state.post?.takeIf { it.switchVisible }?.let { RememberAmount(it.switchOn, model::setRememberAmount) }
            when {
                // The accounts are chosen in the cards of the amounts.
                state.isFx -> Unit
                state.kind == EntryKind.Transfer -> {
                    Caption("Откуда", state.fromBalance)
                    Accounts(state.fromAccounts, model::selectAccount)
                    Caption("Куда", state.toBalance)
                    Accounts(state.toAccounts, model::selectToAccount)
                }
                else -> Accounts(state.fromAccounts, model::selectAccount, model::expandAccounts.takeIf { state.showMoreAccounts })
            }
            state.goalRow?.let { Goals(it, model::selectGoal) }
            if (state.categoryMode != CategoryMode.None) {
                if (state.categoryMode == CategoryMode.TransferOptional) Caption("Из какого конверта", bottom = ChipRoom)
                Tiles(state.categoryItems, state.selectedCategoryKey, model::toggleCategory) { onStep(EntryStep.Categories) }
            }
            if (state.futureNote != null) FutureLine(state.dateChip)
            Fields(
                link,
                CommentField(state.comment, model::setComment, model::onCommentFocus, onDone = { if (!state.isEdit) model.openKeypad() }),
            ) {
                if (state.isEdit) LinkField("calendar_today", "Дата", state.dateChip) { onStep(EntryStep.Date) }
                if (state.showPayee) LinkField("storefront", "Получатель", state.payeeName, hint = "из последних") { onStep(EntryStep.Payee) }
                if (state.showTags) TagsField(state.tagLabels) { onStep(EntryStep.Tags) }
            }
            state.recorded?.let { Recorded(it) }
            if (state.isEdit) DeleteRow(model::delete)
        }
    }
}

/** «Цель» of a transfer to the savings, an income on them or a withdrawal. */
@Composable
private fun Goals(row: GoalRowUi, onSelect: (SavingsGoalId?) -> Unit) {
    Caption(row.label)
    ChipRow { row.options.forEach { goal -> Chip(goal.name, if (goal.goalId == null) "tray" else "target", goal.selected) { onSelect(goal.goalId) } } }
    row.note?.let { Caption(it) }
}

@Composable
internal fun CurrencyMenu(state: EntryUiState.Ready, model: EntryViewModel) {
    val chip = state.currencyChip ?: return
    val code = chip.label.substringAfterLast(' ')
    val choices = state.currencySheet.map { row -> MenuChoice("${row.code.value}, ${row.avatar}", row.selected) { model.selectCurrency(row.code) } }
    MenuAnchor("Валюта, $code", choices) { MenuPill(code) }
}

/** What a system menu opens from; the touch takes 44 points. */
@Composable
internal fun MenuPill(text: String) {
    Box(Modifier.heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
        Row(
            Modifier.clip(CircleShape).background(IosTheme.colors.fill).heightIn(min = 36.dp).padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IosText(text, IosTheme.type.subheadline.copy(fontWeight = FontWeight.Medium), IosTheme.colors.label, Modifier.weight(1f, fill = false), maxLines = 1)
            MtIcon("arrow_drop_down", size = 18.dp, tint = IosTheme.colors.secondary)
        }
    }
}
