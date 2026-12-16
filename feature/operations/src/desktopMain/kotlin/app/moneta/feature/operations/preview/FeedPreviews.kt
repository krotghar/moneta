package app.moneta.feature.operations.preview

import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.feature.operations.feed.FeedRoute
import app.moneta.feature.operations.feed.FeedStart
import app.moneta.feature.operations.feed.FeedDetail
import app.moneta.core.model.recurring.RecurringPlanner
import org.koin.core.KoinApplication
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

private const val WIDE_WIDTH = 1200
private const val WIDE_HEIGHT = 800

/** The wide window of W3.1: the feed at the left, at the right nothing, an edit, a new operation, an occurrence, a debt. */
internal fun wideFeedPreviews(): List<PreviewScreen> = listOf(
    widePreview("feed-wide") { null },
    widePreview("feed-wide-edit") { app ->
        val operations = runBlocking { app.koin.get<OperationRepository>().observeOperations().first() }
        FeedDetail.Operation(operations.first { it.details is OperationDetails.Expense }.id)
    },
    widePreview("feed-wide-new") { FeedDetail.New },
    widePreview("feed-wide-planned") { app ->
        val view = runBlocking { app.koin.get<RecurringPlanner>().observeFeed().first() }
        FeedDetail.Planned(view.expected.first { (it.rule.details as? OperationDetails.Expense)?.amountMinor == RENT_MINOR }.key)
    },
    widePreview("feed-wide-search", query = "север") { null },
)

private fun widePreview(name: String, query: String? = null, detail: (KoinApplication) -> FeedDetail?) =
    PreviewScreen(name, height = WIDE_HEIGHT, width = WIDE_WIDTH) { app ->
        FeedRoute(PreviewNavigator, FeedStart(query = query, detail = detail(app)))
    }

private fun syncPreview(name: String, button: SyncButtonState, fails: Boolean = false) = PreviewScreen(name) { app ->
    app.koin.get<PreviewSyncControl>().apply {
        state.value = button
        this.fails = fails
    }
    FeedRoute(PreviewNavigator)
}
