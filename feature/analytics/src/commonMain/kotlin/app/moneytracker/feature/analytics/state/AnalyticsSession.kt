package app.moneytracker.feature.analytics.state

import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.analytics.AnalyticsService
import app.moneytracker.core.analytics.AnalyticsState
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.recurring.RecurringPatternKey
import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.core.model.repository.CategoryRepository
import app.moneytracker.core.model.repository.PayeeRepository
import app.moneytracker.core.model.repository.TagRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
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
        .shareIn(scope, SharingStarted.WhileSubscribed(KEEP_BOOK_MILLIS), replay = 1)

    val refs: SharedFlow<AnalyticsRefs> = combine(
        categories.observeCategories(includeArchived = true),
        accounts.observeAccounts(includeArchived = true),
        payees.observePayees(),
        tags.observeTags(includeArchived = true),
    ) { categoryList, accountList, payeeList, tagList -> AnalyticsRefs(categoryList, accountList, payeeList, tagList) }
        .shareIn(scope, SharingStarted.WhileSubscribed(KEEP_BOOK_MILLIS), replay = 1)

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

    private companion object {
        const val KEEP_BOOK_MILLIS = 30_000L
    }
}
