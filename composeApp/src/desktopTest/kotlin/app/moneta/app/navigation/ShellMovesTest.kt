package app.moneta.app.navigation

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.input.key.Key
import app.moneta.core.designsystem.component.MtGuardedForm
import app.moneta.core.designsystem.component.MtLeaveGuard
import app.moneta.core.designsystem.component.MtShortcut
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.designsystem.undo.UndoRefused
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.operation.OperationId
import app.moneta.feature.operations.deletion.OperationDeletion
import app.moneta.feature.operations.feed.FeedRequests
import app.moneta.feature.reconcile.logic.ReconcileMemory
import app.moneta.sync.client.engine.SyncStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.uuid.Uuid

private val first = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000001"))
private val second = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000002"))
private val account = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000003"))

private fun connected(device: String) = SyncStatus.Connected("Family", null, device, null, 0, false, null, 0)

private class RecordingDeletion : OperationDeletion {
    override val pending: StateFlow<OperationId?> = MutableStateFlow(null)
    override val messages: Flow<String> = emptyFlow()
    val restored = mutableListOf<OperationId>()
    val settled = mutableListOf<OperationId>()

    override fun delete(id: OperationId) = error("unexpected")

    override fun undo(id: OperationId) = error("unexpected")

    override suspend fun takeBack(id: OperationId) {
        restored += id
    }

    override fun settle(id: OperationId) {
        settled += id
    }
}

private class Editor(override var dirty: Boolean = true, override var writing: Boolean = false) : MtGuardedForm {
    override fun save() = Unit

    override fun close() = Unit
}

@OptIn(ExperimentalCoroutinesApi::class)
class ShellMovesTest {

    /** Lets the waiting request see the answer. */
    private fun TestScope.answered() {
        Snapshot.sendApplyNotifications()
        runCurrent()
    }

    private fun TestScope.request(guard: MtLeaveGuard, log: MutableList<String>) {
        backgroundScope.launch { guard.leaveForRequest(drop = { log += "dropped" }) { log += "moved" } }
        runCurrent()
    }

    @Test
    fun `WHEN a request arrives with nothing typed EXPECT it runs at once`() = runTest {
        // Prepare
        val log = mutableListOf<String>()
        val expected = listOf("moved")

        // Do
        request(MtLeaveGuard(), log)
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a request waits for the answer EXPECT it is neither run nor dropped`() = runTest {
        // Prepare
        val guard = MtLeaveGuard().apply { attach(Editor()) }
        val log = mutableListOf<String>()
        val expected = emptyList<String>()

        // Do
        request(guard, log)
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the typed text is discarded EXPECT the request runs once`() = runTest {
        // Prepare
        val guard = MtLeaveGuard().apply { attach(Editor()) }
        val log = mutableListOf<String>()
        request(guard, log)
        val expected = listOf("moved")

        // Do
        guard.discard()
        answered()
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the user stays EXPECT the request dropped`() = runTest {
        // Prepare
        val guard = MtLeaveGuard().apply { attach(Editor()) }
        val log = mutableListOf<String>()
        request(guard, log)
        val expected = listOf("dropped")

        // Do
        guard.stay()
        answered()
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the editor leaves the screen without an answer EXPECT the request kept`() = runTest {
        // Prepare
        val editor = Editor()
        val guard = MtLeaveGuard().apply { attach(editor) }
        val log = mutableListOf<String>()
        request(guard, log)
        val expected = emptyList<String>()

        // Do
        guard.detach(editor)
        answered()
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a request arrives during a write EXPECT it run after the write`() = runTest {
        // Prepare
        val guard = MtLeaveGuard().apply { attach(Editor(dirty = false, writing = true)) }
        val log = mutableListOf<String>()
        request(guard, log)
        val expected = listOf("closed", "moved")

        // Do
        answered()
        guard.written { log += "closed" }
        answered()
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the write a request waits for fails EXPECT the request dropped`() = runTest {
        // Prepare
        val guard = MtLeaveGuard().apply { attach(Editor(writing = true)) }
        val log = mutableListOf<String>()
        request(guard, log)
        val expected = listOf("dropped")

        // Do
        answered()
        guard.stay()
        answered()
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the keys of the panel are pressed EXPECT their commands`() {
        // Prepare
        val expected = listOf(ShellKey.NewOperation, ShellKey.Section(0), ShellKey.Section(4), ShellKey.Undo, null, null)

        // Do
        val actual = listOf(
            MtShortcut(Key.N),
            MtShortcut(Key.One),
            MtShortcut(Key.Five),
            MtShortcut(Key.Z, command = true),
            MtShortcut(Key.Z, command = true, shift = true),
            MtShortcut(Key.N, command = true),
        ).map { shellKey(it, panel = true) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there is no panel EXPECT only undo`() {
        // Prepare
        val expected = listOf(null, null, ShellKey.Undo)

        // Do
        val actual = listOf(MtShortcut(Key.N), MtShortcut(Key.Two), MtShortcut(Key.Z, command = true)).map { shellKey(it, panel = false) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two deletions are undone by the keyboard EXPECT both restored last first`() = runTest {
        // Prepare
        val deletion = RecordingDeletion()
        val history = UndoHistory()
        recordDeletion(first, deletion, history)
        recordDeletion(second, deletion, history)
        val expected = listOf(second, first)

        // Do
        history.undoLast()
        history.undoLast()
        val actual = deletion.restored

        // Check
        assertEquals(expected, actual)
        assertEquals(listOf(first, second), deletion.settled)
    }

    @Test
    fun `WHEN a deletion cannot be undone EXPECT the reason in the message`() = runTest {
        // Prepare
        val reason = "Не вернуть: операцию удалили раньше"
        val deletion = object : OperationDeletion by RecordingDeletion() {
            override suspend fun takeBack(id: OperationId): Unit = throw UndoRefused(reason)
        }
        val history = UndoHistory()
        recordDeletion(first, deletion, history)

        // Do
        history.undoLast()
        val actual = history.notice.value?.text

        // Check
        assertEquals(reason, actual)
    }

    private fun familyScope(history: UndoHistory, requests: FeedRequests) = FamilyScope(history, requests, ReconcileMemory()).apply {
        onSync(connected("one"))
        history.record("edit") {}
        requests.selectAccount(account)
    }

    @Test
    fun `WHEN the device joins anew EXPECT the history and the account filter forgotten`() {
        // Prepare
        val history = UndoHistory()
        val requests = FeedRequests()
        val scope = familyScope(history, requests)
        val expected = null to null

        // Do
        scope.onSync(SyncStatus.NotConnected)
        val actual = history.notice.value to requests.account.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the same family only syncs EXPECT the history kept`() {
        // Prepare
        val history = UndoHistory()
        val requests = FeedRequests()
        val scope = familyScope(history, requests)
        val expected = "edit" to account

        // Do
        scope.onSync(SyncStatus.Outdated)
        scope.onSync(connected("one"))
        val actual = history.notice.value?.text to requests.account.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the device joins anew EXPECT the category asked for forgotten`() {
        // Prepare
        val requests = FeedRequests()
        val scope = familyScope(UndoHistory(), requests)
        requests.openCategory(CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000004")), YearMonth(2026, 12))

        // Do
        scope.onSync(SyncStatus.NotConnected)
        val actual = requests.categoryPending.value

        // Check
        assertNull(actual)
    }
}
