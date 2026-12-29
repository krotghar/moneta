package app.moneta.sync.client.web

import kotlinx.coroutines.flow.StateFlow

/** The other open tabs of this browser: they share the sign-in, each has its own database and unsent edits. */
interface BrowserTabs {
    /** How many times other tabs said that they signed in or out. */
    val changes: StateFlow<Int>

    /** Tells the other tabs that the sign-in of the browser changed. */
    fun announce()

    /** How many edits the other tabs would lose if the browser signed out now. */
    suspend fun unsentElsewhere(): Long
}
