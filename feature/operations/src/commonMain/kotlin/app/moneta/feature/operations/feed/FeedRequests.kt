package app.moneta.feature.operations.feed

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.datetime.YearMonth

/** How a new operation is typed on a wide window: in the form of the card or, by N, in the entry line of the table. */
enum class NewOperation { Form, Line }

/** «Открыть таблицей» of an envelope: the operations of the category in the month. */
class CategoryRequest(val categoryId: CategoryId, val month: YearMonth)

/**
 * What the shell of the wide layout asks of the feed, one per app: it waits here until the feed is composed. Whoever
 * asks has already asked the leave guard about unsaved text.
 */
class FeedRequests {
    private val newPending = MutableStateFlow<NewOperation?>(null)
    private val accountFilter = MutableStateFlow<AccountId?>(null)
    private val category = MutableStateFlow<CategoryRequest?>(null)
    private val bar = MutableStateFlow(false)

    /** A new operation waits for the feed to open it. */
    val newOperationPending: StateFlow<NewOperation?> = newPending.asStateFlow()

    /** The account the feed is filtered by: the feed's chip and the side panel show the same. */
    val account: StateFlow<AccountId?> = accountFilter.asStateFlow()

    /** A category to show waits for the feed. */
    val categoryPending: StateFlow<CategoryRequest?> = category.asStateFlow()

    /** The bar of the marked rows is on the screen: the messages of the shell stand above it. */
    val barShown: StateFlow<Boolean> = bar.asStateFlow()

    private var screen: Any? = null

    /**
     * [owner] stands for a new app screen (an activity), which starts without the filter of the one before. The new
     * screen may appear before the old one is gone.
     */
    fun enterScreen(owner: Any) {
        if (screen != null && screen !== owner) forget()
        screen = owner
    }

    /** The screen of [owner] is gone for good. Ignored when a newer one has taken its place. */
    fun leaveScreen(owner: Any) {
        if (screen !== owner) return
        screen = null
        forget()
    }

    /** The account filter and the category asked for belong to the screen and to the family. */
    fun forget() {
        accountFilter.value = null
        category.value = null
    }

    fun newOperation(way: NewOperation = NewOperation.Form) {
        newPending.value = way
    }

    /** Once per [newOperation]: the caller opens the entry. */
    fun takeNewOperation(): NewOperation? = newPending.getAndUpdate { null }

    fun openCategory(categoryId: CategoryId, month: YearMonth) {
        category.value = CategoryRequest(categoryId, month)
    }

    /** Once per [openCategory]: the caller shows it. */
    fun takeCategory(): CategoryRequest? = category.getAndUpdate { null }

    fun showBar(shown: Boolean) {
        bar.value = shown
    }

    fun toggleAccount(id: AccountId) = selectAccount(id.takeUnless { it == accountFilter.value })

    fun selectAccount(id: AccountId?) {
        accountFilter.value = id
    }
}
