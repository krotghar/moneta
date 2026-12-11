package app.moneta.feature.operations.preview

import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.feature.operations.feed.FeedRoute
import app.moneta.feature.operations.feed.FeedStart
import app.moneta.core.model.common.SyncButtonState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/** The rent of the canvas: 250 000 ֏ in minor units. */
private const val RENT_MINOR = 25_000_000L

/**
 * Feed standing on the anchor, scrolled into the planned days (the chip «К сегодня»), the sheet of the rent, and
 * the feed without operations and rules.
 */
internal fun feedPreviews(): List<PreviewScreen> = listOf(
    PreviewScreen("feed-today") { FeedRoute(PreviewNavigator) },
    PreviewScreen("feed-future") { FeedRoute(PreviewNavigator, FeedStart(atTop = true)) },
    PreviewScreen("feed-search") { FeedRoute(PreviewNavigator, FeedStart(query = "север")) },
    PreviewScreen("feed-search-amount") { FeedRoute(PreviewNavigator, FeedStart(query = "2 400")) },
    PreviewScreen("feed-search-empty") { FeedRoute(PreviewNavigator, FeedStart(query = "нет такого")) },
    PreviewScreen("feed-sheet") { app ->
        val rules = app.koin.get<RecurringOperationRepository>()
        val rent = runBlocking { rules.observeRecurringOperations().first() }
            .first { (it.details as? OperationDetails.Expense)?.amountMinor == RENT_MINOR }
        FeedRoute(PreviewNavigator, FeedStart(sheetOfRule = rent.id))
    },
    syncPreview("feed-sync-done", PreviewSyncControl.DONE),
    syncPreview("feed-sync-running", PreviewSyncControl.RUNNING),
    syncPreview("feed-sync-pending", PreviewSyncControl.PENDING),
    syncPreview("feed-sync-error", PreviewSyncControl.ERROR, fails = true),
    syncPreview("feed-sync-attention", PreviewSyncControl.ATTENTION),
    PreviewScreen("feed-empty") { app ->
        runBlocking {
            val rules = app.koin.get<RecurringOperationRepository>()
            val operations = app.koin.get<OperationRepository>()
            rules.observeRecurringOperations().first().forEach { rules.delete(it.id) }
            operations.observeOperations().first().forEach { operations.delete(it.id) }
        }
        FeedRoute(PreviewNavigator)
    },
)

private fun syncPreview(name: String, button: SyncButtonState, fails: Boolean = false) = PreviewScreen(name) { app ->
    app.koin.get<PreviewSyncControl>().apply {
        state.value = button
        this.fails = fails
    }
    FeedRoute(PreviewNavigator)
}
