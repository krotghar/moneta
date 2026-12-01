package app.moneytracker.feature.operations.deletion

import app.moneytracker.core.model.common.DomainException
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.core.model.repository.OperationRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Deletes at once and brings the operation back with `OperationRepository.restore` on «Вернуть». */
internal class RepositoryOperationDeletion(
    private val operations: OperationRepository,
    private val scope: CoroutineScope,
) : OperationDeletion {

    private val mutex = Mutex()
    private val pendingState = MutableStateFlow<OperationId?>(null)
    private val messageChannel = Channel<String>(Channel.BUFFERED)

    override val pending: StateFlow<OperationId?> = pendingState
    override val messages: Flow<String> = messageChannel.receiveAsFlow()

    override fun delete(id: OperationId) {
        pendingState.value = id
        scope.launch {
            try {
                mutex.withLock { operations.delete(id) }
            } catch (_: DomainException) {
                // already deleted elsewhere: `pending` stays, the snackbar is shown as usual and «Вернуть» brings it back
            }
        }
    }

    override fun undo(id: OperationId) {
        pendingState.compareAndSet(id, null)
        scope.launch {
            try {
                mutex.withLock { operations.restore(id) }
            } catch (_: DomainException) {
                messageChannel.send("Не удалось вернуть операцию")
            }
        }
    }

    override fun settle(id: OperationId) {
        pendingState.compareAndSet(id, null)
    }
}
