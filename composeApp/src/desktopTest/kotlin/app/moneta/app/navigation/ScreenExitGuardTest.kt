package app.moneta.app.navigation

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.operation.OperationId
import app.moneta.feature.operations.deletion.OperationDeletion
import app.moneta.feature.operations.feed.FeedRequests
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val operation = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000001"))
private val account = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000002"))

private class PendingDeletion : OperationDeletion {
    override val pending: StateFlow<OperationId?> = MutableStateFlow(operation)
    override val messages: Flow<String> = emptyFlow()
    val settled = mutableListOf<OperationId>()

    override fun delete(id: OperationId) = error("unexpected")

    override fun undo(id: OperationId) = error("unexpected")

    override suspend fun takeBack(id: OperationId) = error("unexpected")

    override fun settle(id: OperationId) {
        settled += id
    }
}

class ScreenExitGuardTest {
    private val feed = FeedRequests()
    private val deletion = PendingDeletion()

    private fun screen(): ViewModelStore = ViewModelStore().also { store ->
        val factory = viewModelFactory { initializer { ScreenExitGuard(deletion, feed) } }
        val created: ScreenExitGuard = ViewModelProvider.create(store, factory)[ScreenExitGuard::class]
    }

    @Test
    fun `WHEN the app screen is closed EXPECT the deletion settled and no filter left`() {
        // Prepare
        val screen = screen()
        feed.selectAccount(account)
        val expected: Pair<List<OperationId>, AccountId?> = listOf(operation) to null

        // Do
        screen.clear()
        val actual: Pair<List<OperationId>, AccountId?> = deletion.settled to feed.account.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another app screen replaces this one EXPECT the filter not carried over`() {
        // Prepare
        val old = screen()
        feed.selectAccount(account)
        val expected: Pair<AccountId?, AccountId?> = null to account

        // Do
        screen()
        val carried = feed.account.value
        feed.selectAccount(account)
        old.clear()
        val actual: Pair<AccountId?, AccountId?> = carried to feed.account.value

        // Check
        assertEquals(expected, actual)
    }
}
