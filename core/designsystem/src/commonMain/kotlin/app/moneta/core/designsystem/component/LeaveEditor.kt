package app.moneta.core.designsystem.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import kotlinx.coroutines.flow.StateFlow

/**
 * The leave question of an editor that is not an [MtCardForm]. [onBack] — the editor is a screen of its own: the system «back»
 * with something typed goes through it (and so asks) instead of popping the screen silently.
 */
@Composable
fun MtLeaveEditor(edited: Boolean, onDiscard: () -> Unit, onBack: (() -> Unit)?, saving: StateFlow<Boolean>? = null) {
    MtLeaveQuestion(edited, writing = { saving?.value == true }, onDiscard = onDiscard)
    val guard = LocalLeaveGuard.current
    // A failed write: the user stays with the error, the move that waited is dropped.
    LaunchedEffect(guard, saving) {
        if (saving == null) return@LaunchedEffect
        var was = saving.value
        saving.collect { now ->
            if (was && !now) guard?.stay()
            was = now
        }
    }
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = guard != null && edited && onBack != null,
        onBackCompleted = { onBack?.invoke() },
    )
}

/** [close] after a save or a deletion: there is nothing left to ask about. */
@Composable
fun rememberMtDone(close: () -> Unit): () -> Unit {
    val guard by rememberUpdatedState(LocalLeaveGuard.current)
    val current by rememberUpdatedState(close)
    return remember { { guard?.written(current) ?: current() } }
}
