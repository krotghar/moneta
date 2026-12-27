package app.moneta.feature.debts.person

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.designsystem.undo.undoOnlyIf
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.debt.DebtLedger
import app.moneta.core.model.debt.DebtPerson
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.feature.debts.logic.DebtPersonMapper
import app.moneta.feature.debts.logic.DebtPersonUi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface DebtPersonUiState {
    data object Loading : DebtPersonUiState

    data object NotFound : DebtPersonUiState

    data class Content(val person: DebtPersonUi) : DebtPersonUiState
}

internal const val HAS_OPERATIONS_MESSAGE = "Сначала удалите операции с этим человеком"

/** The card of one person: the saldo, the history, «Переименовать» and «Удалить». */
class DebtPersonViewModel(
    private val payeeId: PayeeId,
    operations: OperationRepository,
    private val payees: PayeeRepository,
    accounts: AccountRepository,
    today: TodaySource,
    private val undo: UndoHistory = UndoHistory(),
) : ViewModel() {

    val state: StateFlow<DebtPersonUiState> = combine(
        operations.observeOperations(OperationFilter(kind = OperationKind.DEBT)),
        payees.observePayees(),
        accounts.observeAccounts(includeArchived = true),
        today.observeToday(),
    ) { operationList, payeeList, accountList, day ->
        val payee = payeeList.firstOrNull { it.id == payeeId }
        if (payee == null) {
            DebtPersonUiState.NotFound
        } else {
            val currencies = accountList.associate { it.id to it.currency }
            val person = DebtLedger.people(operationList, currencies, payeeList, day).firstOrNull { it.payeeId == payeeId }
                ?: DebtPerson(payeeId, payee.name, emptyList(), day)
            val history = DebtLedger.history(operationList, currencies, payeeId)
            DebtPersonUiState.Content(
                DebtPersonMapper.ui(person, history, accountList.associate { it.id to it.name }, day),
            ) as DebtPersonUiState
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), DebtPersonUiState.Loading)

    private val messageChannel = Channel<String>(Channel.BUFFERED)
    private val closedChannel = Channel<Unit>(Channel.BUFFERED)

    val messages: Flow<String> = messageChannel.receiveAsFlow()

    /** The person is gone (deleted): the screen goes back. */
    val closed: Flow<Unit> = closedChannel.receiveAsFlow()

    private var writes = 0

    /** A rename or a deletion is under way: its undo step is not there yet. */
    val writing: Boolean get() = writes > 0

    /** [undoable] — the card of a wide window; a phone has no history to show. */
    fun rename(name: String, undoable: Boolean = false) = write {
        val wanted = name.trim()
        try {
            val previous = currentName()
            payees.rename(payeeId, wanted)
            if (undoable && previous != null && previous != wanted) {
                undo.record("Переименовано: $wanted", "Вернули: $wanted → $previous") {
                    undoOnlyIf(currentName() == wanted) { "Не вернуть: имя с тех пор изменили" }
                    undoOnlyIf(payees.findByName(previous).let { it == null || it == payeeId }) { "Не вернуть: имя «$previous» уже занято" }
                    payees.rename(payeeId, previous)
                }
            }
        } catch (_: DomainException.InvalidInput) {
            messageChannel.send("Введите имя")
        } catch (_: DomainException) {
            messageChannel.send("Не удалось переименовать")
        }
    }

    /** Only a person without operations (and rules) can be deleted: the money must not be lost by mistake. */
    fun delete(undoable: Boolean = false) = write {
        try {
            val name = currentName()
            payees.delete(payeeId)
            if (undoable && name != null) {
                undo.record("Удалён: $name", "Вернули: $name") {
                    // Someone has taken the name meanwhile: a second person with it would split the debts.
                    undoOnlyIf(payees.findByName(name) == null) { "Не вернуть: имя «$name» уже занято" }
                    payees.create(name)
                }
            }
            closedChannel.send(Unit)
        } catch (_: DomainException.Conflict) {
            messageChannel.send(HAS_OPERATIONS_MESSAGE)
        } catch (_: DomainException) {
            messageChannel.send("Не удалось удалить")
        }
    }

    private suspend fun currentName(): String? = payees.observePayees().first().firstOrNull { it.id == payeeId }?.name

    /** To the end even if the card goes: a written change must get its step. */
    private fun write(block: suspend () -> Unit) {
        writes++
        viewModelScope.launch {
            try {
                withContext(NonCancellable) { block() }
            } finally {
                writes--
            }
        }
    }
}

private const val STOP_TIMEOUT_MILLIS = 5_000L
