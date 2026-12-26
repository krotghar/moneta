package app.moneta.feature.operations.table

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import app.moneta.core.designsystem.component.MtCardCloseButton
import app.moneta.core.designsystem.component.PlannedSheetContent
import app.moneta.core.designsystem.component.menuAnchor
import app.moneta.core.designsystem.mapping.PlannedLookup
import app.moneta.core.designsystem.mapping.PlannedOccurrenceUi
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.navigation.Navigator
import app.moneta.feature.operations.entry.EntryScreen
import app.moneta.feature.operations.entry.EntryTarget
import app.moneta.feature.operations.feed.FeedDetail
import app.moneta.feature.operations.feed.ruleRoute

/** The card next to the table, by [detail]. */
@Composable
internal fun TableCard(detail: FeedDetail?, host: TableHost, content: TableUiState.Content?, navigator: Navigator) {
    val close = host.card::close
    when (detail) {
        null -> Unit
        is FeedDetail.Operation -> if (content != null) OperationCard(detail.id, host, content.base)
        // Back to the card of the operation, which closes by itself if the form has deleted it.
        is FeedDetail.Edit -> EntryScreen(navigator, EntryTarget.Edit(detail.id), onClose = { host.card.show(FeedDetail.Operation(detail.id).encode()) })
        FeedDetail.New -> EntryScreen(navigator, EntryTarget.New, onClose = close)
        is FeedDetail.Post -> EntryScreen(
            navigator,
            EntryTarget.Post(detail.key.recurringOperationId, detail.key.date, detail.editPlanned),
            onClose = close,
        )
        is FeedDetail.Planned -> if (content != null) Planned(detail, host, content.base, navigator)
    }
}

@Composable
private fun Planned(detail: FeedDetail.Planned, host: TableHost, base: TableBase, navigator: Navigator) {
    val occurrence = base.expected.firstOrNull { it.key == detail.key }
    val refs = base.refs
    val sheet = occurrence?.let { PlannedOccurrenceUi.sheet(it, PlannedLookup(refs.names.accounts, refs.names.categories, refs.names.payees)) }
    // Posted or skipped, here or elsewhere. While it is being posted here, the card of the operation comes instead.
    val gone = sheet == null && detail.encode() !in host.posting
    LaunchedEffect(gone) { if (gone) host.card.replace(null) }
    if (occurrence == null || sheet == null) return
    var anchor by remember { mutableStateOf(Rect.Zero) }
    Column(Modifier.fillMaxSize()) {
        MtCardCloseButton(Modifier.align(Alignment.End).padding(top = Spacing.space2, end = Spacing.space2))
        PlannedSheetContent(
            ui = sheet,
            onPost = { host.post(occurrence, anchor) },
            onSkip = { host.skip(occurrence) },
            onRule = { navigator.navigateTo(ruleRoute(detail.key)) },
            onEdit = { host.openPostForm(occurrence, editPlanned = true) },
            modifier = Modifier.menuAnchor { anchor = it },
        )
    }
}
