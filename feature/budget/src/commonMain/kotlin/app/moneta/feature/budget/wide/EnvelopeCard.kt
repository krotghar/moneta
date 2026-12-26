package app.moneta.feature.budget.wide

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.moneta.core.budget.BreakdownLine
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.core.designsystem.component.MtCardHeader
import app.moneta.core.designsystem.component.WideButton
import app.moneta.core.designsystem.component.WideButtonStyle
import app.moneta.core.designsystem.component.WideSize
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.category.CategoryId
import app.moneta.feature.budget.state.AllocateEditor
import app.moneta.feature.budget.state.BudgetUiState
import app.moneta.feature.budget.state.CardPart
import app.moneta.feature.budget.state.EnvelopeMover
import app.moneta.feature.budget.state.EnvelopeRole
import app.moneta.feature.budget.state.EnvelopeUi
import app.moneta.feature.budget.state.MoveEnd
import app.moneta.feature.budget.state.PartKind
import app.moneta.feature.budget.state.QuickKind
import app.moneta.feature.budget.state.SpendingWindow
import app.moneta.feature.budget.state.envelopeParts
import app.moneta.feature.budget.state.quickAmountsOf
import app.moneta.feature.budget.ui.RuDates
import app.moneta.feature.budget.ui.operationTitle
import app.moneta.feature.budget.ui.overspendingOf
import app.moneta.feature.budget.ui.overspentName
import app.moneta.feature.budget.ui.overspentWarning
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minusMonth

private const val FIRST_OPERATIONS = 7
private const val FIRST_OPERATIONS_WIDEST = 16

/** «Взять из другого конверта» of [categoryId] asked for from the menu of a row. */
internal class TakeRequest(val categoryId: CategoryId?, val onDone: () -> Unit)

/** Label of a line of «из чего». */
@Composable
internal fun PartLine(part: CardPart, month: YearMonth, caption: String? = null) {
    val label = when (part.kind) {
        PartKind.Carry -> "Осталось с ${RuDates.genitive(month.minusMonth())}"
        PartKind.Allocated -> "Распределено"
        PartKind.Spent -> "Потрачено"
        PartKind.Refunds -> "Возвраты"
        PartKind.Covered -> if (part.amount.amountMinor > 0) "Покрыто родителем" else "Покрыл перерасход"
    }
    val signed = part.kind != PartKind.Carry && part.amount.amountMinor > 0
    CardLine(label, (if (signed) "+" else "") + AllocateEditor.plain(part.amount), caption = caption)
}

/** The note of the carryover line: last month's minus went to «Свободные». */
internal fun carryCaption(state: BudgetUiState.Ready, envelope: EnvelopeUi): String? = overspendingOf(state, envelope.categoryId)?.let {
    val previous = state.month.minusMonth()
    "перерасход ${RuDates.genitive(previous)} (${AllocateEditor.plain(-it.amount)}) списан из Свободных ${RuDates.genitive(state.month)}"
}

/** «Ожидается в декабре»: awaited recurring expenses, for reference. */
internal fun LazyListScope.plannedOperations(
    state: BudgetUiState.Ready,
    envelopes: List<EnvelopeUi>,
    actions: CardActions,
) {
    val lines = envelopes.flatMap { envelope ->
        envelope.expected?.lines.orEmpty().filterIsInstance<BreakdownLine.ExpectedRecurringLine>().map { envelope to it }
    }.sortedBy { it.second.date }
    if (lines.isEmpty()) return
    item { CardTitle("Ожидается в ${RuDates.prepositional(state.month)}") }
    items(lines) { (envelope, line) ->
        val note = state.names.recurring[line.recurringOperationId]
        CardOperation(
            RuDates.shortDate(line.date),
            note?.payee ?: note?.comment ?: envelope.name,
            AllocateEditor.plain(line.amount),
            color = MonetaTheme.extendedColors.planned,
            onClick = { actions.postRecurring(line.recurringOperationId, line.date) },
        )
    }
    item { CardNote("Справочно: из «Доступно» не вычитаются") }
}

/** The operations of [envelopes] in the month, the newest first: a few, then by hundreds. */
@Composable
internal fun operationsBlock(
    state: BudgetUiState.Ready,
    envelopes: List<EnvelopeUi>,
    openTable: () -> Unit,
): LazyListScope.() -> Unit {
    val first = if (LocalWindowLayout.current.size == WideSize.ExtraLarge) FIRST_OPERATIONS_WIDEST else FIRST_OPERATIONS
    var more by remember { mutableIntStateOf(0) }
    val lines = remember(envelopes) {
        envelopes.flatMap { it.activity.lines }.filterIsInstance<BreakdownLine.OperationLine>().sortedByDescending { it.date }
    }
    return {
        if (lines.isNotEmpty()) {
            val count = RuDates.plural(lines.size, "операция", "операции", "операций")
            item {
                CardTitle(
                    "$count в ${RuDates.prepositional(state.month)}",
                    action = "Открыть таблицей",
                    actionHint = "Все операции категории за ${RuDates.nominative(state.month)}",
                    onAction = openTable,
                )
            }
            items(SpendingWindow.shown(lines, first + more)) { line ->
                val incoming = line.amount.amountMinor > 0
                CardOperation(
                    RuDates.shortDate(line.date),
                    operationTitle(line, state.names, incoming = incoming, refund = incoming),
                    (if (incoming) "+" else "") + AllocateEditor.plain(line.amount),
                )
            }
            if (SpendingWindow.hasMore(lines.size, first + more)) {
                item {
                    WideButton(
                        "Показать ещё",
                        { more += SpendingWindow.PAGE_SIZE },
                        Modifier.padding(horizontal = CardSide),
                        style = WideButtonStyle.Text,
                    )
                }
            }
        }
    }
}

/** Quick amounts, the move blocks and the release of one envelope. */
@Composable
internal fun EnvelopeActions(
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
    quickAmountsOf(state, envelope.categoryId, currentMonth).filterNot { releases && it.kind == QuickKind.ReturnRest }.forEach { quick ->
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
                asked = take.categoryId == envelope.categoryId, onAsked = take.onDone,
            )
        }
        if (!envelope.archived && available.amountMinor >= 0) MoveBlock(state, ends, self, take = false, actions.move)
    }
    if (releases) {
        CardAction("undo", "Вернуть остаток в Свободные") { actions.release(envelope) }
    }
}

internal fun quickIcon(kind: QuickKind): String = when (kind) {
    QuickKind.Cover -> "add_circle"
    QuickKind.LastAllocated -> "history"
    QuickKind.LastSpent -> "receipt_long"
    QuickKind.Usual -> "monitoring"
    QuickKind.ReturnRest,
    QuickKind.CloseFreeMinus,
    -> "undo"
}

@Composable
internal fun EnvelopeCard(
    state: BudgetUiState.Ready,
    envelope: EnvelopeUi,
    currentMonth: YearMonth,
    actions: CardActions,
    onClose: () -> Unit,
    take: TakeRequest,
) {
    val operations = operationsBlock(state, listOf(envelope)) { actions.openTable(envelope.categoryId) }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            MtCardHeader(
                overspentName(envelope),
                onClose,
                subtitle = envelope.groupName.takeIf { envelope.role == EnvelopeRole.Child }
                    ?: "в архиве".takeIf { envelope.archived },
            )
        }
        val available = envelope.available?.total
        item { if (available != null) CardAmount(available) }
        item {
            CardBox {
                envelopeParts(envelope).forEach { part ->
                    PartLine(part, state.month, carryCaption(state, envelope).takeIf { part.kind == PartKind.Carry })
                }
                if (available != null) {
                    HorizontalDivider(Modifier.fillMaxWidth().padding(vertical = 3.dp), color = MonetaTheme.colors.outlineVariant)
                    CardLine(
                        if (available.amountMinor < 0) "Перерасход" else "Доступно",
                        AllocateEditor.plain(available),
                        color = if (available.amountMinor < 0) MonetaTheme.extendedColors.budgetOver else Color.Unspecified,
                        total = true,
                    )
                }
            }
        }
        if (state.canEdit && (available?.amountMinor ?: 0L) < 0L) item { CardWarning(overspentWarning(envelope, state)) }
        item { Column { EnvelopeActions(state, envelope, currentMonth, actions, take) } }
        plannedOperations(state, listOf(envelope), actions)
        operations()
    }
}

@Composable
internal fun NoEnvelopeCard(title: String, onClose: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        MtCardHeader(title, onClose)
        Text(
            "В этом месяце у категории нет конверта",
            Modifier.padding(horizontal = CardSide, vertical = 8.dp),
            style = MonetaTheme.typography.bodyMedium,
            color = MonetaTheme.colors.onSurfaceVariant,
        )
    }
}
