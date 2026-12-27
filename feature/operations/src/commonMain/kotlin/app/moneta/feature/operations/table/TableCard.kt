package app.moneta.feature.operations.table

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import app.moneta.core.navigation.Navigator
import app.moneta.feature.operations.entry.EntryScreen
import app.moneta.feature.operations.entry.EntryTarget
import app.moneta.feature.operations.entry.debt.DebtEntryCard
import app.moneta.feature.operations.feed.FeedDetail
import app.moneta.feature.operations.feed.ruleRoute
import app.moneta.feature.operations.table.card.OperationCard
import app.moneta.feature.operations.table.card.PlannedCard
import app.moneta.feature.operations.table.line.LineHost

/** The card next to the table, by [detail]. */
@Composable
internal fun TableCard(detail: FeedDetail?, host: TableHost, lines: LineHost, content: TableUiState.Content?, navigator: Navigator) {
    // A press anywhere in the card is a click elsewhere for the cell in edit.
    val leaveOnPress = Modifier.pointerInput(host) {
        awaitPointerEventScope {
            while (true) {
                if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) host.leaveField()
            }
        }
    }
    Box(leaveOnPress.onFocusChanged { if (it.hasFocus) lines.opened() }, propagateMinConstraints = true) { CardOf(detail, host, lines, content, navigator) }
}

@Composable
private fun CardOf(detail: FeedDetail?, host: TableHost, lines: LineHost, content: TableUiState.Content?, navigator: Navigator) {
    val close = host.card::close
    when (detail) {
        null -> Unit
        is FeedDetail.Operation -> if (content != null) OperationCard(detail.id, host, content.base)
        // Back to the card of the operation, which closes by itself if the form has deleted it.
        is FeedDetail.Edit -> EntryScreen(navigator, EntryTarget.Edit(detail.id), journal = host.edits.forms, onClose = { host.card.show(FeedDetail.Operation(detail.id).encode()) })
        FeedDetail.New -> EntryScreen(navigator, EntryTarget.New, journal = host.edits.forms, onClose = close)
        FeedDetail.Drafted -> if (content != null) {
            val target = remember { lines.entryDraft(content.base)?.let(EntryTarget::Drafted) ?: EntryTarget.New }
            EntryScreen(navigator, target, journal = host.edits.forms, onClose = close, onSaved = lines::saved)
        }
        FeedDetail.Debt -> if (content != null) {
            val payee = remember { lines.debtPayee(content.base) }
            val prefill = remember { lines.debtPrefill(content.base) }
            DebtEntryCard(payee, kind = null, onClose = close, onSaved = { host.card.replace(null) }, prefill = prefill)
        }
        is FeedDetail.Post -> EntryScreen(
            navigator,
            EntryTarget.Post(detail.key.recurringOperationId, detail.key.date, detail.editPlanned),
            journal = host.edits.forms,
            onClose = close,
        )
        is FeedDetail.Planned -> if (content != null) {
            PlannedCard(detail.key, host, content.base) { navigator.navigateTo(ruleRoute(detail.key)) }
        }
    }
}
