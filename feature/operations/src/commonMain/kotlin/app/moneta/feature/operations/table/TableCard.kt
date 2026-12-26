package app.moneta.feature.operations.table

import androidx.compose.runtime.Composable
import app.moneta.core.navigation.Navigator
import app.moneta.feature.operations.entry.EntryScreen
import app.moneta.feature.operations.entry.EntryTarget
import app.moneta.feature.operations.feed.FeedDetail
import app.moneta.feature.operations.feed.ruleRoute
import app.moneta.feature.operations.table.card.OperationCard
import app.moneta.feature.operations.table.card.PlannedCard

/** The card next to the table, by [detail]. */
@Composable
internal fun TableCard(detail: FeedDetail?, host: TableHost, content: TableUiState.Content?, navigator: Navigator) {
    val close = host.card::close
    when (detail) {
        null -> Unit
        is FeedDetail.Operation -> if (content != null) OperationCard(detail.id, host, content.base)
        // Back to the card of the operation, which closes by itself if the form has deleted it.
        is FeedDetail.Edit -> EntryScreen(navigator, EntryTarget.Edit(detail.id), journal = host.edits.forms, onClose = { host.card.show(FeedDetail.Operation(detail.id).encode()) })
        FeedDetail.New -> EntryScreen(navigator, EntryTarget.New, journal = host.edits.forms, onClose = close)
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
