package app.moneta.feature.analytics.state

import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.AnalyticsService
import app.moneta.core.analytics.AnalyticsState
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.recurring.RecurringPatternKey
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.TagRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch

/**
 * What every screen of the «Аналитика» tab shares: the book (built once, not per screen), the lookups of names and
 * avatars, and the one period of the whole tab. `null` period — the current month of the book's «today».
 */
class AnalyticsSession(
    private val service: AnalyticsService,
    private val accounts: AccountRepository,
    categories: CategoryRepository,
    payees: PayeeRepository,
    tags: TagRepository,
    private val scope: CoroutineScope,
) {
    val book: SharedFlow<AnalyticsState> = service.observeBook()
        .shareIn(scope, SharingStarted.WhileSubscribed(KEEP_BOOK_MILLIS, replayExpirationMillis = 0), replay = 1)

    val refs: SharedFlow<AnalyticsRefs> = combine(
        categories.observeCategories(includeArchived = true),
        accounts.observeAccounts(includeArchived = true),
        payees.observePayees(),
        tags.observeTags(includeArchived = true),
    ) { categoryList, accountList, payeeList, tagList -> AnalyticsRefs(categoryList, accountList, payeeList, tagList) }
        .shareIn(scope, SharingStarted.WhileSubscribed(KEEP_BOOK_MILLIS, replayExpirationMillis = 0), replay = 1)

    private val prewarmed = MutableStateFlow(false)

    /**
     * Builds the book ahead of the first visit, once per process, and leaves: past [book], whose sharing would rebuild it
     * on every edit for another [KEEP_BOOK_MILLIS]. The service gives the built book back while the data is unchanged.
     */
    fun prewarm() {
        if (!prewarmed.compareAndSet(expect = false, update = true)) return
        scope.launch { service.observeBook().first() }
    }

    private val chosenPeriod = MutableStateFlow<AnalyticsPeriod?>(null)
    val period: StateFlow<AnalyticsPeriod?> = chosenPeriod.asStateFlow()

    fun setPeriod(period: AnalyticsPeriod) {
        chosenPeriod.value = period
    }

    // Writes run in the session scope: leaving the screen right after a tap must not cancel them.
    fun hidePattern(key: RecurringPatternKey) {
        scope.launch { service.hidePattern(key) }
    }

    fun unhidePattern(key: RecurringPatternKey) {
        scope.launch { service.unhidePattern(key) }
    }

    fun setCountInSavings(id: AccountId, value: Boolean) {
        scope.launch { accounts.updateCountInSavings(id, value) }
    }

    /** Returns once it is written: the wide layout records how to take it back. */
    suspend fun writeHidden(key: RecurringPatternKey, hidden: Boolean) =
        if (hidden) service.hidePattern(key) else service.unhidePattern(key)

    suspend fun writeCountInSavings(id: AccountId, value: Boolean) = accounts.updateCountInSavings(id, value)

    internal companion object {
        const val KEEP_BOOK_MILLIS = 30_000L
    }
}
