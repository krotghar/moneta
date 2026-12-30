package app.moneta.feature.operations.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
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
import app.moneta.core.designsystem.ios.bars
import app.moneta.core.designsystem.ios.tabular
import app.moneta.core.model.account.goal.SavingsGoalId
import app.moneta.feature.operations.entry.AmountFieldUi
import app.moneta.feature.operations.entry.BalanceUi
import app.moneta.feature.operations.entry.EntryUiMapper
import app.moneta.feature.operations.entry.EntryUiState
import app.moneta.feature.operations.entry.EntryViewModel
import app.moneta.feature.operations.entry.logic.AmountSlot
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.entry.logic.EntryKind
import app.moneta.feature.operations.entry.logic.GoalRowUi
import kotlinx.coroutines.delay

/** Above it is a system keyboard of a question. */
private const val KEYPAD_BARS = 380f

private val kinds = listOf("Расход", "Доход", "Перевод")

@Composable
internal fun EntryForm(link: ScrollLink, state: EntryUiState.Ready, model: EntryViewModel, look: IosEntryLook, fit: IosEntryFit, onStep: (EntryStep) -> Unit) {
    val chips = fit == IosEntryFit.Chips
    val density = LocalDensity.current.density
    var sheet by remember { mutableFloatStateOf(0f) }
    val room = sheet - link.bars
    // Where the whole form does not stand over the keypad: 1 — the signs and the amount are smaller, 2 — a row of the categories goes.
    var step by remember(state.kind, state.foreign == null, state.goalRow == null) { mutableIntStateOf(0) }
    var height by remember { mutableFloatStateOf(0f) }
    if (chips && state.keypadVisible) LaunchedEffect(height, room, state.kind) {
        // The sheet passes through other sizes while it comes up.
        delay(300)
        if (link.bars in 1f..KEYPAD_BARS && height > room + 0.5f && step < 2) step++
    }
    if (fit == IosEntryFit.Leave) SideEffect { link.onDragStart = model::closeKeypad }
    LinkedColumn(link, Modifier.onSizeChanged { sheet = it.height / density }) {
        Column(
            Modifier
                .onSizeChanged { height = it.height / density }
                .padding(bottom = if (chips) 6.dp else 24.dp),
        ) {
            if (state.post == null) {
                NativeSegments(kinds, state.kindIndex, { model.setKind(EntryKind.entries[it]) }, Modifier.padding(horizontal = IosMetrics.Margin))
            }
            if (look == IosEntryLook.Current) Amount(state, model) else AmountCards(state, model, tight = chips, dense = step > 0)
            state.post?.takeIf { it.switchVisible }?.let { RememberAmount(it.switchOn, model::setRememberAmount) }
            if (state.kind == EntryKind.Transfer) {
                Caption("Откуда")
                Accounts(state.fromAccounts, model::selectAccount)
                Caption("Куда")
                Accounts(state.toAccounts, model::selectToAccount)
            } else {
                Accounts(state.fromAccounts, model::selectAccount, model::expandAccounts.takeIf { state.showMoreAccounts }, tight = chips)
            }
            state.goalRow?.let { Goals(it, model::selectGoal) }
            if (state.categoryMode != CategoryMode.None) {
                if (state.categoryMode == CategoryMode.TransferOptional) Caption("Из какого конверта")
                val shown = if (step == 2) state.categoryItems.take(3) else state.categoryItems
                Tiles(shown, state.selectedCategoryKey, state.envelopes, model::toggleCategory, tight = chips, dense = step > 0) { onStep(EntryStep.Categories) }
            }
            if (chips) {
                FieldChips(
                    listOfNotNull(
                        FieldChip("Дата", "calendar_today", state.dateChip) { onStep(EntryStep.Date) }.takeIf { state.isEdit },
                        FieldChip("Получатель", "storefront", state.payeeName) { onStep(EntryStep.Payee) }.takeIf { state.showPayee },
                        FieldChip("Метки", "sell", state.tagLabels.joinToString(" ") { "#${it.name}" }) { onStep(EntryStep.Tags) }.takeIf { state.showTags },
                        FieldChip("Комментарий", "notes", state.comment) { onStep(EntryStep.Comment) },
                    ),
                )
            } else Fields(
                link,
                listOfNotNull(
                    FormField("Дата", state.dateChip, EntryStep.Date).takeIf { state.isEdit },
                    FormField("Получатель", state.payeeName, EntryStep.Payee).takeIf { state.showPayee },
                    FormField("Метки", state.tagLabels.joinToString(" ") { "#${it.name}" }, EntryStep.Tags).takeIf { state.showTags },
                ),
                CommentField(state.comment, model::setComment, model::onCommentFocus, onDone = { if (!state.isEdit) model.openKeypad() }),
                onStep,
            )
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
private fun Amount(state: EntryUiState.Ready, model: EntryViewModel) {
    val foreign = state.foreign
    val first = foreign?.original ?: state.from
    val second = foreign?.account ?: state.to
    val focus = LocalFocusManager.current
    val type = { slot: AmountSlot ->
        focus.clearFocus()
        model.focus(slot)
    }
    val large = IosTheme.type.large
    Column(Modifier.fillMaxWidth().padding(horizontal = IosMetrics.Margin).padding(top = 8.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            // The chip takes the same room on both sides: the amount stays in the middle of the sheet.
            val room = if (state.currencyChip != null && !large) 74.dp else 0.dp
            AmountLine(first, state.keypadVisible && state.focused == AmountSlot.From, if (second != null) 36f else 46f, Modifier.padding(horizontal = room)) { type(AmountSlot.From) }
            if (!large) Box(Modifier.align(Alignment.CenterEnd)) { CurrencyMenu(state, model) }
        }
        if (large) CurrencyMenu(state, model)
        if (second != null) {
            AmountLine(second, state.keypadVisible && state.focused == AmountSlot.To, 28f, quiet = true) { type(AmountSlot.To) }
        }
        UnderAmount(state, first, model::resetAccountAmount)
    }
}

@Composable
internal fun CurrencyMenu(state: EntryUiState.Ready, model: EntryViewModel) {
    val chip = state.currencyChip ?: return
    val code = chip.label.substringAfterLast(' ')
    val choices = state.currencySheet.map { row -> MenuChoice("${row.code.value}, ${row.avatar}", row.selected) { model.selectCurrency(row.code) } }
    MenuAnchor("Валюта, $code", choices) {
        Row(
            Modifier.clip(CircleShape).background(IosTheme.colors.fill).heightIn(min = 36.dp).padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IosText(code, IosTheme.type.subheadline.copy(fontWeight = FontWeight.Medium), IosTheme.colors.label)
            MtIcon("arrow_drop_down", size = 18.dp, tint = IosTheme.colors.secondary)
        }
    }
}

internal const val BALANCE = "баланс "

/** One line under the amount: the result of an expression, the future date, the envelope or the account after saving. */
@Composable
private fun UnderAmount(state: EntryUiState.Ready, first: AmountFieldUi, onRate: () -> Unit) {
    val colors = IosTheme.colors
    val type = IosTheme.type.subheadline.tabular()
    val sum = typedAmount(first.value, first.code).sum
    val envelope = state.from.envelope ?: state.to?.envelope ?: state.foreign?.account?.envelope
    val name = state.categoryItems.firstOrNull { it.key == state.selectedCategoryKey && it.key != EntryUiMapper.NO_CATEGORY_KEY }?.name
    val account = state.foreign?.account ?: state.from
    val balance = state.fromBalance ?: account.labelEnd?.takeIf { it.startsWith(BALANCE) }?.let { BalanceUi(it, account.labelEndNegative) }
    when {
        first.hint != null -> Line(first.hint, type)
        sum != null -> Line(sum, type.copy(fontWeight = FontWeight.SemiBold))
        state.futureNote != null -> Line("${state.dateChip}: будет ждать «Провести»", type, colors.orange)
        envelope != null -> Line(
            "${name ?: envelope.label.replaceFirstChar { it.uppercase() }}: ${envelope.amount}",
            type,
            if (envelope.negative) colors.red else colors.secondary,
        )
        balance != null -> Line("${state.fromAccountName}: ${balance.text.removePrefix(BALANCE)}", type, if (balance.negative) colors.red else colors.secondary)
    }
    state.foreign?.source?.let { SourceLine(it.text, it.resetText != null, onRate) }
    state.rateText?.let { Line(it, IosTheme.type.footnote) }
}

/** Where the rate comes from; [resettable] — the amount on the account was typed by hand. */
@Composable
internal fun SourceLine(text: String, resettable: Boolean, onRate: () -> Unit) {
    Line(text, IosTheme.type.footnote)
    if (resettable) {
        Box(Modifier.heightIn(min = 44.dp).clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onRate), contentAlignment = Alignment.Center) {
            IosText("По курсу", IosTheme.type.subheadline, IosTheme.colors.tint)
        }
    }
}
