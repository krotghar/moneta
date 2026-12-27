package app.moneta.app.navigation

import androidx.lifecycle.ViewModel
import app.moneta.feature.operations.deletion.OperationDeletion
import app.moneta.feature.operations.feed.FeedRequests

/**
 * Lives as long as the app screen, not through a rotation: cleared when the activity is finishing or the window is
 * closed. Then the snackbar «Вернуть» is gone for good, so the pending deletion is settled and does not pop up later,
 * and the account filter does not reach the next screen.
 */
internal class ScreenExitGuard(
    private val deletion: OperationDeletion,
    private val feed: FeedRequests,
) : ViewModel() {

    init {
        feed.enterScreen(this)
    }

    override fun onCleared() {
        deletion.pending.value?.let(deletion::settle)
        feed.leaveScreen(this)
    }
}
