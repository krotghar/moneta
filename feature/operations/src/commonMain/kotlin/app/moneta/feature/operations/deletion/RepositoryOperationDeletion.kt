package app.moneta.feature.operations.deletion

import app.moneta.core.designsystem.undo.UndoRefused
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.repository.DeletedOperation
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Deletes at once; «Вернуть» brings back only what is still as this deletion has left it. */
internal class RepositoryOperationDeletion(
    private val operations: OperationRepository,
    private val recurring: RecurringOperationRepository,
    private val scope: CoroutineScope,
) : OperationDeletion {

    private val mutex = Mutex()
    private val deleted = mutableMapOf<OperationId, DeletedOperation>()
    private val pendingState = MutableStateFlow<OperationId?>(null)
    private val messageChannel = Channel<String>(Channel.BUFFERED)

    override val pending: StateFlow<OperationId?> = pendingState
    override val messages: Flow<String> = messageChannel.receiveAsFlow()

    override fun delete(id: OperationId) {
        pendingState.value = id
        scope.launch {
            mutex.withLock { operations.deleteAll(setOf(id)).forEach { deleted[id] = it } }
        }
    }

    override fun undo(id: OperationId) {
        pendingState.compareAndSet(id, null)
        scope.launch {
            try {
                takeBack(id)
            } catch (refused: UndoRefused) {
                messageChannel.send(refused.text)
            }
        }
    }

    override suspend fun takeBack(id: OperationId) = mutex.withLock {
        val ours = deleted[id] ?: throw UndoRefused("Не вернуть: операцию удалили раньше")
        if (operations.restoreAll(listOf(ours)).isEmpty()) {
            val handled = recurring.observeHandled().first()
            throw UndoRefused(
                if (ours.occurrences.any { it in handled }) {
                    "Не вернуть: этот платёж уже провели или пропустили"
                } else {
                    "Не вернуть: операцию или её счёт с тех пор изменили или удалили"
                },
            )
        }
    }

    override fun settle(id: OperationId) {
        pendingState.compareAndSet(id, null)
    }
}
