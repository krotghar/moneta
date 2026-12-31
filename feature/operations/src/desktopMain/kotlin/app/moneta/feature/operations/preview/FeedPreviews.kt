package app.moneta.feature.operations.preview

import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.feature.operations.feed.FeedRoute
import app.moneta.feature.operations.feed.FeedStart
import app.moneta.feature.operations.feed.FeedDetail
import app.moneta.core.model.common.SyncButtonState
import app.moneta.feature.operations.entry.logic.EntryKind
import app.moneta.feature.operations.table.line.LineDraft
import app.moneta.feature.operations.table.line.LineField
import app.moneta.feature.operations.table.line.LineOptions
import app.moneta.feature.operations.table.line.LineStart
import app.moneta.feature.operations.uncategorized.UncategorizedDestination
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import app.moneta.core.designsystem.component.MtSidebar
import app.moneta.core.designsystem.component.NavItem
import kotlinx.datetime.LocalDate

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
    PreviewScreen("uncategorized") { UncategorizedDestination(PreviewNavigator) },
    PreviewScreen("uncategorized-sheet") { UncategorizedDestination(PreviewNavigator, chooseFirst = true) },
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

private val WIDE_TODAY = LocalDate(2026, 12, 26)

private val wideWindows = listOf(1024 to 768, 1280 to 800, 1440 to 900, 1920 to 1080)

/** Marked rows: the bar under the table and, beside it, the card of the selection. */
private fun marked(name: String, width: Int, height: Int, marks: (PreviewWideIds) -> List<FeedDetail>) =
    PreviewScreen("$name-$width", height, width, WIDE_TODAY) { app ->
        val ids = remember { runBlocking { seedWidePreviewData(app.koin, WIDE_TODAY) } }
        PreviewShell { FeedRoute(PreviewNavigator, FeedStart(marks = marks(ids).mapTo(mutableSetOf()) { it.encode() })) }
    }

private fun markedPreviews(): List<PreviewScreen> {
    val alike = { ids: PreviewWideIds -> listOf(ids.purchase, ids.uncategorized).map(FeedDetail::Operation) }
    return wideWindows.flatMap { (width, height) ->
        listOf(
            marked("feed-wide-marks", width, height, alike),
            marked("feed-wide-marks-mixed", width, height) { ids ->
                listOf(ids.purchase, ids.uncategorized, ids.foreign, ids.exchange, ids.debt, ids.abroad).map(FeedDetail::Operation) +
                    FeedDetail.Planned(ids.overdue)
            },
            marked("feed-wide-marks-planned", width, height) { ids -> ids.waiting.map(FeedDetail::Planned) },
        )
    } + marked("feed-wide-marks", 840, 700, alike)
}

/** The entry line: with a payee typed, with the list of categories under it and for a transfer. */
private fun linePreviews(): List<PreviewScreen> = (listOf(840 to 700) + wideWindows).flatMap { (width, height) ->
    fun line(name: String, start: LineStart) = PreviewScreen("$name-$width", height, width, WIDE_TODAY) { app ->
        remember { runBlocking { seedWidePreviewData(app.koin, WIDE_TODAY) } }
        PreviewShell { FeedRoute(PreviewNavigator, FeedStart(line = start)) }
    }

    fun filled(line: LineDraft) = line.copy(payee = "Кофейня на углу")
    listOf(
        line("feed-wide-line", LineStart(LineField.AMOUNT) { line, _ -> filled(line) }),
        line("feed-wide-line-options", LineStart(LineField.CATEGORY) { line, _ -> filled(line).copy(amount = "1500+300") }),
        line("feed-wide-line-transfer", LineStart(LineField.AMOUNT, "20000") { line, base ->
            LineOptions.withKind(line, EntryKind.Transfer, base.refs, base.allOperations)
        }),
    )
}

/** The table of the wide layout on every step of its width: with nothing open, its filters, its cards and the entry form. */
internal fun wideFeedPreviews(): List<PreviewScreen> = markedPreviews() + linePreviews() + wideWindows.flatMap { (width, height) ->
    fun wide(name: String, query: String? = null, detail: (PreviewWideIds) -> FeedDetail? = { null }) =
        PreviewScreen("$name-$width", height, width, WIDE_TODAY) { app ->
            val ids = remember { runBlocking { seedWidePreviewData(app.koin, WIDE_TODAY) } }
            PreviewShell { FeedRoute(PreviewNavigator, FeedStart(query = query, detail = detail(ids))) }
        }
    listOf(
        wide("feed-wide"),
        wide("feed-wide-operation") { FeedDetail.Operation(it.purchase) },
        wide("feed-wide-todo") { FeedDetail.Operation(it.uncategorized) },
        wide("feed-wide-foreign") { FeedDetail.Operation(it.foreign) },
        wide("feed-wide-exchange") { FeedDetail.Operation(it.exchange) },
        wide("feed-wide-debt") { FeedDetail.Operation(it.debt) },
        wide("feed-wide-reconciled") { FeedDetail.Operation(it.reconciled) },
        wide("feed-wide-form") { FeedDetail.Edit(it.purchase) },
        wide("feed-wide-planned") { FeedDetail.Planned(it.overdue) },
        wide("feed-wide-new") { FeedDetail.New },
        wide("feed-wide-search", query = "север"),
        wide("feed-wide-empty", query = "нет такого"),
    )
}

/** The side panel of the shell takes its room, so the columns are as wide as in the app. */
@Composable
private fun PreviewShell(content: @Composable () -> Unit) {
    val sections = listOf(
        NavItem("Операции", "receipt_long"), NavItem("Счета", "account_balance_wallet"), NavItem("Бюджет", "donut_large"),
        NavItem("Аналитика", "bar_chart"), NavItem("Ещё", "menu"),
    )
    Row(Modifier.fillMaxSize()) {
        MtSidebar(sections, selectedIndex = 0, onSelect = {}, actionText = "Новая операция", onAction = {})
        Box(Modifier.weight(1f)) { content() }
    }
}

private fun syncPreview(name: String, button: SyncButtonState, fails: Boolean = false) = PreviewScreen(name) { app ->
    app.koin.get<PreviewSyncControl>().apply {
        state.value = button
        this.fails = fails
    }
    FeedRoute(PreviewNavigator)
}
