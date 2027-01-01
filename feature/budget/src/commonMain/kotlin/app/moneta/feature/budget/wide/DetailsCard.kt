package app.moneta.feature.budget.wide

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.BreakdownAlert
import app.moneta.core.designsystem.component.EnvelopeRow
import app.moneta.core.designsystem.component.ListHeader
import app.moneta.core.designsystem.component.MtCardHeader
import app.moneta.core.designsystem.content.EnvelopeNoteLine
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.model.category.CategoryId
import app.moneta.feature.budget.state.AllocateEditor
import app.moneta.feature.budget.state.BudgetUiState
import app.moneta.feature.budget.state.EnvelopeMover
import app.moneta.feature.budget.state.EnvelopeUi
import app.moneta.feature.budget.state.MoveEnd
import app.moneta.feature.budget.state.QuickKind
import app.moneta.feature.budget.state.detailsOf
import app.moneta.feature.budget.state.isHiddenArchived
import app.moneta.feature.budget.state.quickAmountsOf
import app.moneta.feature.budget.ui.BudgetSheet
import app.moneta.feature.budget.ui.LinesCard
import app.moneta.feature.budget.ui.MoneyLine
import app.moneta.feature.budget.ui.PlannedLine
import app.moneta.feature.budget.ui.SUBCATEGORIES
import app.moneta.feature.budget.ui.expectedSheetTitle
import app.moneta.feature.budget.ui.operationsTitle
import kotlinx.datetime.YearMonth

/** «Взять из другого конверта» of [categoryId] asked for from the menu of a row. */
internal class TakeRequest(val categoryId: CategoryId?, val onDone: () -> Unit)

/** The card of an envelope or of a group: the same figures and lists as the sheet of a phone, with actions of its own. */
@Composable
internal fun DetailsCard(
    state: BudgetUiState.Ready,
    categoryId: CategoryId,
    currentMonth: YearMonth,
    actions: CardActions,
    onClose: () -> Unit,
    take: TakeRequest,
) {
    val details = remember(state, categoryId, currentMonth) { detailsOf(state, categoryId, currentMonth) }
    if (details == null) {
        NoEnvelopeCard(state.names.categories[categoryId].orEmpty(), onClose)
        return
    }
    val group = state.groups.firstOrNull { it.categoryId == categoryId && it.hasSubcategories }
    val own = state.envelopes.firstOrNull { it.categoryId == categoryId }
    LazyColumn(Modifier.fillMaxSize()) {
        item { MtCardHeader(details.title, onClose, subtitle = details.subtitle) }
        item {
            val extended = MonetaTheme.extendedColors
            CardAmount(
                details.amount,
                when {
                    details.amount.amountMinor > 0 -> extended.budgetOk
                    details.amount.amountMinor < 0 -> extended.budgetOver
                    else -> MonetaTheme.colors.onSurfaceVariant
                },
            )
        }
        item { LinesCard(details.sum, MonetaTheme.colors.surface, MtShapes.md) }
        details.warning?.let { item { BreakdownAlert(it, Modifier.padding(top = 8.dp)) } }
        details.note?.let { item { EnvelopeNoteLine(it, stacked = false, Modifier.padding(start = CardSide, end = CardSide, top = 8.dp)) } }
        if (group != null && own != null && state.canEdit && !own.isHiddenArchived()) {
            item(key = "amount") { GroupAmount(state, own, actions) }
        }
        if (own != null) item { Column(Modifier.padding(top = 8.dp)) { EnvelopeActions(state, own, currentMonth, actions, take) } }
        if (details.planned.isNotEmpty()) {
            item {
                ListHeader(
                    title = expectedSheetTitle(state.month),
                    trailing = formatAmount(-details.plannedTotal, AmountSign.Auto),
                    planned = true,
                    wraps = true,
                )
            }
            items(details.planned) { planned -> PlannedLine(planned.row) { actions.postRecurring(planned.recurringId, planned.date) } }
        }
        details.shortage?.let { item { EnvelopeNoteLine(it, stacked = false, Modifier.padding(horizontal = CardSide, vertical = 4.dp)) } }
        if (details.children.isNotEmpty()) {
            item { ListHeader(title = SUBCATEGORIES) }
            items(details.children) { (id, row) ->
                EnvelopeRow(row, onClick = { actions.show(BudgetSheet.Envelope(id)) }, chevron = false)
            }
        }
        if (details.operations.isNotEmpty()) {
            item {
                CardTitle(
                    operationsTitle(details.operations.size, state.month),
                    action = "Открыть таблицей",
                    actionHint = "Все операции категории за ${RuDates.nominative(state.month)}",
                    onAction = { actions.openTable(categoryId) },
                )
            }
            items(details.operations) { MoneyLine(it, actions.openOperation) }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

/** Quick amounts, the move blocks and the release of one envelope. */
@Composable
private fun EnvelopeActions(
    state: BudgetUiState.Ready,
    envelope: EnvelopeUi,
    currentMonth: YearMonth,
    actions: CardActions,
    take: TakeRequest,
) {
    if (!state.canEdit) return
    // The release works on the current month, so past months do not offer it.
    val releases = envelope.archived && (envelope.available?.total?.amountMinor ?: 0L) > 0L &&
        state.month >= maxOf(currentMonth, state.startMonth)
    // The release takes the rest of later months too: the smaller action of the same name is not listed beside it.
    quickAmountsOf(state, envelope.categoryId, currentMonth)
        .filterNot { releases && it.kind == QuickKind.ReturnRest }
        // Covering first, then what gives money back, then what asks for more.
        .sortedBy {
            when (it.kind) {
                QuickKind.Cover -> 0
                QuickKind.ReturnRest, QuickKind.CloseFreeMinus -> 1
                else -> 2
            }
        }
        .forEach { quick ->
            CardAction(quickIcon(quick.kind), quick.label, AllocateEditor.plain(quick.amount)) { actions.write(envelope, quick.input) }
        }
    val ends = EnvelopeMover.ends(state)
    val self = EnvelopeMover.find(ends, MoveEnd.Envelope(envelope.categoryId))
    val available = envelope.available?.total
    if (self != null && available != null) {
        // As on the phone: an archived envelope only takes what closes its minus, and gives back by «Вернуть остаток».
        if (!envelope.archived || available.amountMinor < 0) {
            MoveBlock(
                state, ends, self, take = true, actions.move,
                asked = take.categoryId == envelope.categoryId, onAsked = take.onDone, onClosed = actions.focusTable,
            )
        }
        if (!envelope.archived && available.amountMinor >= 0) {
            MoveBlock(state, ends, self, take = false, actions.move, onClosed = actions.focusTable)
        }
    }
    if (releases) {
        CardAction("undo", "Вернуть остаток в Свободные") { actions.release(envelope) }
    }
}

internal fun quickIcon(kind: QuickKind): String = when (kind) {
    QuickKind.Cover -> "input"
    QuickKind.LastAllocated -> "history"
    QuickKind.LastSpent -> "receipt_long"
    QuickKind.Usual -> "trending_up"
    QuickKind.ReturnRest,
    QuickKind.CloseFreeMinus,
    -> "undo"
}

@Composable
private fun NoEnvelopeCard(title: String, onClose: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        MtCardHeader(title, onClose)
        Text(
            "В этом месяце у категории нет конверта",
            Modifier.padding(horizontal = CardSide, vertical = 8.dp),
            style = MonetaTheme.roles.body,
            color = MonetaTheme.colors.onSurfaceVariant,
        )
    }
}
