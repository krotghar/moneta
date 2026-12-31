package app.moneta.feature.operations.ios

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.moneta.core.designsystem.component.SkeletonKind
import app.moneta.core.designsystem.ios.Haptics
import app.moneta.core.designsystem.ios.IosPlanned
import app.moneta.core.designsystem.ios.IosScreen
import app.moneta.core.designsystem.ios.IosSkeleton
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.feature.operations.feed.FeedEvent
import app.moneta.feature.operations.feed.FeedUiState
import app.moneta.feature.operations.feed.OperationsFeedViewModel
import app.moneta.feature.operations.table.OperationEdits
import app.moneta.feature.operations.uncategorized.UncategorizedViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.core.Koin
import platform.UIKit.UIViewController

/** What the feed asks of the native shell. */
interface IosFeedNavigator {
    /** The sheet of the entry on [target]. */
    fun openEntry(target: IosEntryTarget)

    /** The sheet of a planned payment. */
    fun openPlanned(planned: IosPlanned)

    /** The list of the operations without a category. */
    fun openUncategorized()

    /** The search field has been opened or closed: the bar hides its magnifier under it. */
    fun showSearching(on: Boolean)

    fun showMessage(text: String)
}

private const val SEARCH_PAUSE_MILLIS = 250L

/** The feed for the native shell: the Compose content, and what the bar and the search field above it do. */
@OptIn(FlowPreview::class)
class IosFeedScreen(koin: Koin, private val navigator: IosFeedNavigator) : IosScreen() {
    private val feed: OperationsFeedViewModel = keep("feed", koin.get())
    private val uncategorized: UncategorizedViewModel = keep("uncategorized", koin.get())
    private val edits: OperationEdits = koin.get()
    private val today: TodaySource = koin.get()

    /** The feed is filtered after a pause in typing, as on the other platforms; an emptied field — at once. */
    private val query = MutableStateFlow("")

    init {
        scope.launch { query.drop(1).debounce { if (it.isEmpty()) 0 else SEARCH_PAUSE_MILLIS }.collect(feed::setQuery) }
        scope.launch { edits.messages.collect(navigator::showMessage) }
        scope.launch { feed.events.collect { if (it is FeedEvent.Message) navigator.showMessage(it.text) } }
    }

    /** The magnifier of the bar. */
    fun toggleSearch() {
        if (searchText == null) {
            searchText = ""
            searchOpened = true
            navigator.showSearching(true)
        } else {
            closeSearch()
        }
    }

    private fun openPlanned(key: OccurrenceKey) {
        scope.launch {
            val sheet = (feed.state.value as? FeedUiState.Content)?.occurrences?.get(key) ?: return@launch
            navigator.openPlanned(IosPlanned.of(key, sheet, today.observeToday().first()))
        }
    }

    private fun closeSearch() {
        searchText = null
        query.value = ""
        navigator.showSearching(false)
    }

    private val actions = FeedActions(
        open = { navigator.openEntry(IosEntryTarget.Edit(it.value.toString())) },
        repeat = { navigator.openEntry(IosEntryTarget.Repeat(it.value.toString())) },
        delete = { edits.delete(it) },
        openPlanned = ::openPlanned,
        post = { key -> edits.post(key, onForm = { navigator.openEntry(key.toTarget()) }, onPosted = { Haptics.success() }) },
        skip = { edits.skip(it) },
        uncategorized = navigator::openUncategorized,
        toPlanned = { link.onScrollRequest(0.0, true) },
        more = feed::loadMore,
        search = {
            searchText = it
            query.value = it
        },
        closeSearch = ::closeSearch,
        toggleAwaiting = { awaitingOpen = !awaitingOpen },
        newOperation = { navigator.openEntry(IosEntryTarget.New()) },
        filters = FilterActions(feed::setMonth, feed::setAccount, feed::setCategory, feed::setTag, feed::resetChips),
        searchTakesFocus = { searchOpened.also { searchOpened = false } },
    )

    /** What the feed was last put to its anchor for: another filter starts from there, another tab does not. */
    private var stoodFor: Any? = null

    /** The text of the search field, `null` while it is closed. */
    private var searchOpened = false
    private var searchText by mutableStateOf<String?>(null)

    /** «Ждут «Провести»» stays folded while the app lives. */
    private var awaitingOpen by mutableStateOf(true)

    override val controller: UIViewController = content {
        val state by feed.state.collectAsState()
        val loose by uncategorized.state.collectAsState()
        val day by remember { today.observeToday() }.collectAsState(null)
        val feedContent = state as? FeedUiState.Content
        val now = day
        if (feedContent != null && now != null) {
            val items = remember(feedContent, loose, searchText, awaitingOpen) { iosFeed(feedContent, loose, searchText, awaitingOpen) }
            FeedList(link, items, feedContent.hasMore, actions)
            val shown = feedContent.filter to (searchText != null)
            LaunchedEffect(shown) {
                if (stoodFor != shown) link.stand()
                stoodFor = shown
            }
        } else {
            IosSkeleton(link, SkeletonKind.Rows)
        }
    }
}

internal fun OccurrenceKey.toTarget() = IosEntryTarget.Post(recurringOperationId.value.toString(), date.toString(), planned = false)

internal fun operationId(text: String) = OperationId(kotlin.uuid.Uuid.parse(text))
