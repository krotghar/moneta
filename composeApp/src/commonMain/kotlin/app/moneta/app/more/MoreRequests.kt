package app.moneta.app.more

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate

/** A request to open a tab of «Ещё» from outside; waits until the screen is there to take it. */
class MoreRequests {
    private val requested = MutableStateFlow<MoreTab?>(null)
    val pending: StateFlow<MoreTab?> = requested.asStateFlow()

    fun open(tab: MoreTab) {
        requested.value = tab
    }

    fun take(): MoreTab? = requested.getAndUpdate { null }
}
