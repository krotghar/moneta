package app.moneta.feature.operations.ios

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import app.moneta.core.designsystem.ios.IosMetrics
import app.moneta.core.designsystem.ios.LinkedColumn
import app.moneta.core.designsystem.ios.NativeSegments
import app.moneta.core.designsystem.ios.ScrollLink
import app.moneta.feature.operations.entry.debt.DebtEntryUiState
import app.moneta.feature.operations.entry.debt.DebtEntryViewModel

/** A debt: given, taken or returned; the person, the account and, for a given one, the envelope. */
@Composable
internal fun DebtForm(link: ScrollLink, state: DebtEntryUiState.Ready, model: DebtEntryViewModel, onStep: (EntryStep) -> Unit) {
    LinkedColumn(link) {
        Column(Modifier.padding(bottom = FormGap)) {
            if (state.post == null) {
                NativeSegments(state.segments, state.segmentIndex, model::setSegment, Modifier.padding(horizontal = IosMetrics.Margin))
            }
            DebtAmountCard(state, model::placeCaret)
            state.post?.takeIf { it.switchVisible }?.let { RememberAmount(it.switchOn, model::setRememberAmount) }
            ChipRow {
                state.newPerson?.let { name -> Chip(name, "person", selected = true) { onStep(EntryStep.NewPerson) } }
                state.people.forEach { person -> Chip(person.name, "person", person.selected) { model.selectPerson(person.id) } }
                if (state.post == null && state.newPerson == null) Chip("Новый человек", "add", selected = false) { onStep(EntryStep.NewPerson) }
            }
            Accounts(state.accounts, model::selectAccount, model::expandAccounts.takeIf { state.showMoreAccounts })
            state.envelope?.let { envelope ->
                Caption("Из какого конверта", bottom = ChipRoom)
                Tiles(envelope.items, envelope.selectedKey, model::selectCategory) { onStep(EntryStep.Categories) }
            }
            if (state.futureNote != null) FutureLine(state.dateChip)
            Fields(
                link,
                CommentField(
                    state.comment,
                    model::setComment,
                    onFocus = { focused -> if (focused) model.closeKeypad() },
                    onDone = { if (!state.isEdit) model.openKeypad() },
                ),
            ) { if (state.isEdit) LinkField("calendar_today", "Дата", state.dateChip) { onStep(EntryStep.Date) } }
            state.recorded?.let { Recorded(it) }
            if (state.isEdit) DeleteRow(model::delete)
        }
    }
}
