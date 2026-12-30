package app.moneta.app.navigation

import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.input.key.Key
import app.moneta.core.designsystem.component.MtLeaveGuard
import app.moneta.core.designsystem.component.MtShortcut
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.operation.OperationId
import app.moneta.feature.operations.deletion.OperationDeletion
import app.moneta.feature.operations.feed.FeedRequests
import app.moneta.feature.reconcile.logic.ReconcileMemory
import app.moneta.sync.client.engine.SyncStatus
import kotlinx.coroutines.flow.first

/**
 * A request from outside the app (shortcut, widget, invitation link): [move] runs at once or after the answer about
 * unsaved text, and takes the request from its inbox itself. An answer that keeps the editor drops the request
 * ([drop]), so it does not come back at the next switch of a section.
 */
internal suspend fun MtLeaveGuard.leaveForRequest(drop: () -> Unit, move: () -> Unit) {
    var moved = false
    leave {
        moved = true
        move()
    }
    if (moved) return
    snapshotFlow { moveWaiting }.first { !it }
    // The editor gone without an answer (the window narrowed) is not a refusal.
    if (!moved && formOpen) drop()
}

internal sealed interface ShellKey {
    /** The entry line of the operations table; the form has the button of the side panel. */
    data object NewLine : ShellKey
    data object Undo : ShellKey
    data class Section(val index: Int) : ShellKey
}

private val sectionKeys = listOf(Key.One, Key.Two, Key.Three, Key.Four, Key.Five)

/** [panel] — the side panel is on screen; without it (a full screen) only undo works. */
internal fun shellKey(shortcut: MtShortcut, panel: Boolean): ShellKey? = when {
    shortcut.shift -> null
    shortcut.command -> ShellKey.Undo.takeIf { shortcut.key == Key.Z }
    !panel -> null
    shortcut.key == Key.N -> ShellKey.NewLine
    else -> sectionKeys.indexOf(shortcut.key).takeIf { it >= 0 }?.let(ShellKey::Section)
}

/** A deletion of the wide layout: «Вернуть» of the message and Ctrl/Cmd+Z, each deletion a step of its own. */
internal fun recordDeletion(id: OperationId, deletion: OperationDeletion, history: UndoHistory) {
    history.record("Операция удалена") { deletion.takeBack(id) }
    deletion.settle(id)
}

/**
 * Forgets what belongs to the family the device has left or changed, a web tab signing out included. Lives as long as
 * the app, so a change that happened while the shell was not on screen (the sign-in gate of the web) is seen too.
 */
internal class FamilyScope(
    private val history: UndoHistory,
    private val feed: FeedRequests,
    private val reconciliations: ReconcileMemory,
) {
    private var seen = false
    private var device: String? = null

    fun onSync(status: SyncStatus) {
        if (status == SyncStatus.Outdated) return
        val now = (status as? SyncStatus.Connected)?.deviceId
        if (seen && now != device) {
            history.clear()
            feed.forget()
            reconciliations.clear()
        }
        seen = true
        device = now
    }
}
