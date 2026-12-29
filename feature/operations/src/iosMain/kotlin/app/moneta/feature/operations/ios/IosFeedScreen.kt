package app.moneta.feature.operations.ios

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.uikit.OnFocusBehavior
import androidx.compose.ui.window.ComposeUIViewController
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.ScrollLink
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.feature.operations.feed.FeedEvent
import app.moneta.feature.operations.feed.FeedUiState
import app.moneta.feature.operations.feed.OperationsFeedViewModel
import app.moneta.feature.operations.table.OperationEdits
import app.moneta.feature.operations.uncategorized.UncategorizedViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import org.koin.core.Koin
import platform.UIKit.UIViewController

/** What the feed asks of the native shell. */
interface IosFeedNavigator {
    /** The sheet of the entry on [target]. */
    fun openEntry(target: IosEntryTarget)

    /** The list of the operations without a category. */
    fun openUncategorized()

    fun showMessage(text: String)

    /** The arrow in the bar: [title] — what it takes back, `null` — nothing to take back. */
    fun showUndo(title: String?)
}

private const val SEARCH_PAUSE_MILLIS = 250L

/** The feed for the native shell: the Compose content, and what the bar and the search field above it do. */
@OptIn(FlowPreview::class)
class IosFeedScreen(koin: Koin, private val navigator: IosFeedNavigator, private val onReady: () -> Unit) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val feed: OperationsFeedViewModel = koin.get()
    private val uncategorized: UncategorizedViewModel = koin.get()
    private val edits: OperationEdits = koin.get()
    private val undo: UndoHistory = koin.get()
    private val today: TodaySource = koin.get()

    /** The feed is filtered after a pause in typing, as on the other platforms; an emptied field — at once. */
    private val query = MutableStateFlow("")

    val link = ScrollLink()

    init {
        scope.launch { query.drop(1).debounce { if (it.isEmpty()) 0 else SEARCH_PAUSE_MILLIS }.collect(feed::setQuery) }
        scope.launch { edits.messages.collect(navigator::showMessage) }
        scope.launch { feed.events.collect { if (it is FeedEvent.Message) navigator.showMessage(it.text) } }
        scope.launch {
            undo.notice.collect { notice ->
                // The result of an undo is seen in the list itself; a refusal has to be said.
                if (notice != null && (!notice.canUndo || notice.isRetry)) {
                    if (notice.isRetry || !notice.text.startsWith("Вернули") && !notice.text.startsWith("Отменено")) navigator.showMessage(notice.text)
                }
                navigator.showUndo(notice?.takeIf { it.canUndo && !it.isRetry }?.text)
            }
        }
    }

    /** The magnifier of the bar. */
    fun toggleSearch() {
        if (searchText == null) {
            searchText = ""
            searchOpened = true
            link.onScrollRequest(0.0, true)
        } else {
            closeSearch()
        }
    }

    private fun closeSearch() {
        searchText = null
        query.value = ""
    }

    fun undoLast() {
        val notice = undo.notice.value ?: return
        scope.launch { undo.undo(notice) }
    }

    /** The screen where it was done is left: the arrow goes. */
    fun dropUndo() {
        undo.notice.value?.let(undo::dismiss)
    }

    private val actions = FeedActions(
        open = { navigator.openEntry(IosEntryTarget.Edit(it.value.toString())) },
        repeat = { navigator.openEntry(IosEntryTarget.Repeat(it.value.toString())) },
        delete = { edits.delete(it) },
        openPlanned = { navigator.openEntry(it.toTarget()) },
        post = { key -> edits.post(key, onForm = { navigator.openEntry(key.toTarget()) }) },
        skip = { edits.skip(it) },
        uncategorized = navigator::openUncategorized,
        togglePlanned = { plannedOpen = !plannedOpen },
        more = feed::loadMore,
        search = {
            searchText = it
            query.value = it
        },
        closeSearch = ::closeSearch,
        account = feed::setAccount,
        searchTakesFocus = { searchOpened.also { searchOpened = false } },
    )

    private var plannedOpen by mutableStateOf(false)

    /** The text of the search field, `null` while it is closed. */
    private var searchOpened = false
    private var searchText by mutableStateOf<String?>(null)

    @OptIn(ExperimentalComposeUiApi::class)
    val controller: UIViewController = ComposeUIViewController(configure = { opaque = false; onFocusBehavior = OnFocusBehavior.DoNothing }) {
        val state by feed.state.collectAsState()
        val loose by uncategorized.state.collectAsState()
        val day by remember { today.observeToday() }.collectAsState(null)
        val content = state as? FeedUiState.Content
        val now = day
        IosTheme {
            if (content != null && now != null) {
                val items = remember(content, loose, now, plannedOpen, searchText) { iosFeed(content, loose, now, plannedOpen, searchText) }
                FeedList(link, items, content.hasMore, actions)
                remember { onReady() }
            }
        }
    }
}

private fun OccurrenceKey.toTarget() = IosEntryTarget.Post(recurringOperationId.value.toString(), date.toString())

internal fun operationId(text: String) = OperationId(kotlin.uuid.Uuid.parse(text))
