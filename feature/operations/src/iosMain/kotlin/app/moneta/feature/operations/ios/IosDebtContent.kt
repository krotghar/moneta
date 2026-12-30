package app.moneta.feature.operations.ios

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.ios.IosMetrics
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.LinkedColumn
import app.moneta.core.designsystem.ios.NativeSegments
import app.moneta.core.designsystem.ios.ScrollLink
import app.moneta.core.designsystem.ios.tabular
import app.moneta.core.model.money.Money
import app.moneta.feature.operations.entry.debt.DebtEntryUiState
import app.moneta.feature.operations.entry.debt.DebtEntryViewModel

/** A debt: given, taken or returned; the person, the account and, for a given one, the envelope. */
@Composable
internal fun DebtForm(link: ScrollLink, state: DebtEntryUiState.Ready, left: Map<String, Money>, model: DebtEntryViewModel, look: IosEntryLook, onStep: (EntryStep) -> Unit) {
    val focus = LocalFocusManager.current
    LinkedColumn(link) {
        Column(Modifier.padding(bottom = 24.dp)) {
            if (state.post == null) {
                NativeSegments(state.segments, state.segmentIndex, model::setSegment, Modifier.padding(horizontal = IosMetrics.Margin))
            }
            if (look == IosEntryLook.Current) {
                Column(Modifier.fillMaxWidth().padding(horizontal = IosMetrics.Margin).padding(top = 8.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    AmountLine(state.amount, state.keypadVisible, 46f) {
                        focus.clearFocus()
                        model.openKeypad()
                    }
                    UnderDebt(state)
                }
            } else {
                DebtAmountCard(state, model::placeCaret)
            }
            state.post?.takeIf { it.switchVisible }?.let { RememberAmount(it.switchOn, model::setRememberAmount) }
            ChipRow {
                state.newPerson?.let { name -> Chip(name, "person", selected = true) { onStep(EntryStep.NewPerson) } }
                state.people.forEach { person -> Chip(person.name, "person", person.selected) { model.selectPerson(person.id) } }
                if (state.post == null && state.newPerson == null) Chip("Новый человек", "add", selected = false) { onStep(EntryStep.NewPerson) }
            }
            Accounts(state.accounts, model::selectAccount, model::expandAccounts.takeIf { state.showMoreAccounts })
            state.envelope?.let { envelope ->
                Caption("Из какого конверта")
                Tiles(envelope.items, envelope.selectedKey, left, model::selectCategory) { onStep(EntryStep.Categories) }
            }
            Fields(
                link,
                listOfNotNull(FormField("Дата", state.dateChip, EntryStep.Date).takeIf { state.isEdit }),
                CommentField(
                    state.comment,
                    model::setComment,
                    onFocus = { focused -> if (focused) model.closeKeypad() },
                    onDone = { if (!state.isEdit) model.openKeypad() },
                ),
                onStep,
            )
            state.recorded?.let { Recorded(it) }
            if (state.isEdit) DeleteRow(model::delete)
        }
    }
}

/** The result of an expression, the future day, what the debt becomes or what it is now. */
@Composable
private fun UnderDebt(state: DebtEntryUiState.Ready) {
    val type = IosTheme.type.subheadline.tabular()
    val sum = typedAmount(state.amount.value, state.amount.code).sum
    val text = state.hint ?: state.amount.labelEnd
    when {
        sum != null -> Line(sum, type.copy(fontWeight = FontWeight.SemiBold))
        state.futureNote != null -> Line("${state.dateChip}: будет ждать «Провести»", type, IosTheme.colors.orange)
        // The form does not move when the line comes.
        else -> Line(text ?: "\u00A0", type)
    }
    state.otherCurrencyNote?.let { Line(it, IosTheme.type.footnote) }
}
