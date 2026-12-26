package app.moneta.feature.operations.feed

import app.moneta.core.model.account.AccountId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What the shell of the wide layout asks of the feed, one per app: it waits here until the feed is composed. Whoever
 * asks has already asked the leave guard about unsaved text.
 */
class FeedRequests {
    private val newPending = MutableStateFlow(false)
    private val accountFilter = MutableStateFlow<AccountId?>(null)

    /** A new operation waits for the feed to open it. */
    val newOperationPending: StateFlow<Boolean> = newPending.asStateFlow()

    /** The account the feed is filtered by: the feed's chip and the side panel show the same. */
    val account: StateFlow<AccountId?> = accountFilter.asStateFlow()

    fun newOperation() {
        newPending.value = true
    }

    /** `true` once per [newOperation]: the caller opens the entry. */
    fun takeNewOperation(): Boolean = newPending.compareAndSet(expect = true, update = false)

    fun toggleAccount(id: AccountId) = selectAccount(id.takeUnless { it == accountFilter.value })

    fun selectAccount(id: AccountId?) {
        accountFilter.value = id
    }
}
