package app.moneta.feature.reconcile.logic

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.designsystem.undo.UndoRefused
import app.moneta.core.designsystem.undo.takeBack
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.hasBankStatement
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.navigation.OperationEditorRoute
import app.moneta.imports.statement.StatementParser
import app.moneta.imports.statement.model.Statement
import app.moneta.imports.statement.model.StatementParseResult
import app.moneta.imports.statement.reconcile.reconcile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.minus
import kotlin.math.abs

private const val TOLERANCE_DAYS = 3

/**
 * One model for the whole flow: the start screen, the result and the sheets over it. The app changes nothing by itself:
 * every operation below is an action of the user, and the choices «Не учитывать» and «Оставить» live as long as the model.
 *
 * [initialAccountId] is the account of the route; without a live card or bank account of that id the first one is chosen.
 */
class ReconcileViewModel internal constructor(
    private val initialAccountId: AccountId?,
    private val operations: OperationRepository,
    private val accounts: AccountRepository,
    categories: CategoryRepository,
    payees: PayeeRepository,
    todaySource: TodaySource,
    private val recurring: RecurringOperationRepository,
    private val parseDispatcher: CoroutineDispatcher = Dispatchers.Default,
    internal val kept: KeptSession = KeptSession(initialAccountId),
) : ViewModel() {

    private val session = kept.state
    private var parsing: Job? = null
    /** The session as it was before the file being read now. */
    private var replaced: ReconcileSession? = null
    private val messageChannel = Channel<ReconcileMessage>(Channel.BUFFERED)

    private data class Live(val accountId: AccountId, val statement: Statement, val operations: List<Operation>, val balance: Money?)

    private val chipAccounts: Flow<List<Account>> = accounts.observeAccounts(includeArchived = false)
        .map { list -> list.filter { it.type.hasBankStatement() } }

    private val effectiveAccountId: Flow<AccountId?> = combine(session.map { it.accountId }.distinctUntilChanged(), chipAccounts) { chosen, list ->
        chosen?.takeIf { id -> list.any { it.id == id } } ?: list.firstOrNull()?.id
    }.distinctUntilChanged()

    private val lookups: Flow<ReconcileLookups> = combine(
        accounts.observeAccounts(includeArchived = true),
        categories.observeCategories(includeArchived = true),
        payees.observePayees(),
        todaySource.observeToday(),
    ) { accountList, categoryList, payeeList, today -> ReconcileLookups(accountList, categoryList, payeeList, today) }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val live: Flow<Live?> = combine(
        effectiveAccountId,
        session.map { (it.file as? FileState.Loaded)?.statement }.distinctUntilChanged(),
    ) { id, statement -> id to statement }
        .distinctUntilChanged()
        .flatMapLatest { (id, statement) ->
            if (id == null || statement == null) {
                flowOf(null)
            } else {
                val from = statement.period.start.minus(TOLERANCE_DAYS, DateTimeUnit.DAY)
                val to = statement.period.endInclusive
                combine(
                    operations.observeOperations(OperationFilter(accountId = id, from = from, to = to)),
                    accounts.observeBalances(asOf = to),
                ) { list, balances -> Live(id, statement, list, balances.firstOrNull { it.accountId == id }?.balance) }
            }
        }

    val ui: StateFlow<ReconcileUiState> = combine(session, lookups, effectiveAccountId, live) { current, names, accountId, data ->
        buildState(current, names, accountId, data)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ReconcileUiState())

    val messages: Flow<ReconcileMessage> = messageChannel.receiveAsFlow()

    /** The table of the wide screen. Lazy: a phone never counts it; kept, so a return finds the rows at once. */
    internal val wide: StateFlow<WideResultUi?> = combine(session, lookups, effectiveAccountId, live) { current, names, accountId, data ->
        buildWide(current, names, accountId, data)
    }.stateIn(viewModelScope, SharingStarted.Lazily, null)

    private fun buildWide(current: ReconcileSession, names: ReconcileLookups, accountId: AccountId?, data: Live?): WideResultUi? {
        val account = accountId?.let(names.accountsById::get) ?: return null
        val statement = (current.file as? FileState.Loaded)?.statement ?: return null
        if (current.page != ReconcilePage.Result || account.currency != statement.currency) return null
        if (account.id != current.accountId) return null
        val ready = data?.takeIf { it.accountId == accountId && it.statement === statement } ?: return null
        val reconciliation = reconcile(statement, account.id, account.currency, ready.operations, current.ignored, current.kept)
        return WideReconcile.result(statement, account, reconciliation, ready.balance, names, current.showMatched)
    }

    private fun buildState(current: ReconcileSession, names: ReconcileLookups, accountId: AccountId?, data: Live?): ReconcileUiState {
        val account = accountId?.let(names.accountsById::get)
        val file = ReconcileUiMapper.file(current.file, account?.currency)
        val statement = (current.file as? FileState.Loaded)?.statement
        val canCompare = file is FileUi.Loaded && account != null
        // The decisions and the result belong to the account of the session, never to the one that took its place.
        val page = if (canCompare && accountId == current.accountId) current.page else ReconcilePage.Start
        val ready = data?.takeIf { it.accountId == accountId && it.statement === statement }
        var result: ResultUi? = null
        var sheet: SheetUi? = null
        if (page == ReconcilePage.Result && canCompare && statement != null && ready != null) {
            val reconciliation = reconcile(statement, account.id, account.currency, ready.operations, current.ignored, current.kept)
            result = ReconcileUiMapper.result(statement, account, reconciliation, ready.balance, names, current.tab, current.showAllMatched)
            sheet = when (val target = current.sheet) {
                null -> null
                is SheetTarget.Row -> reconciliation.missingInApp.firstOrNull { it.row.index == target.index }
                    ?.let { ReconcileUiMapper.missingAppSheet(it, statement, account, names) }
                is SheetTarget.Operation -> reconciliation.missingInStatement.firstOrNull { it.operation.id == target.id }
                    ?.let { ReconcileUiMapper.missingStatementSheet(it, account, names) }
            }
        }
        return ReconcileUiState(
            accounts = ReconcileUiMapper.chips(names.accounts),
            selectedAccountId = accountId,
            file = file,
            page = page,
            canCompare = canCompare,
            result = result,
            sheet = sheet,
        )
    }

    fun selectAccount(id: AccountId) = session.update {
        it.copy(
            accountId = id, page = ReconcilePage.Start, sheet = null, ignored = emptySet(), kept = emptySet(),
            showAllMatched = false, showMatched = false,
        )
    }

    fun showMatched(show: Boolean) = session.update { it.copy(showMatched = show) }

    /**
     * The bytes of the chosen file; a new file starts the session over. [replace] is given the session of before the
     * choice and the change that applies the read file.
     */
    internal fun pickedFile(
        name: String,
        bytes: ByteArray,
        replace: (before: ReconcileSession, change: () -> Unit) -> Unit,
    ) {
        if (session.value.file != FileState.Loading) replaced = session.value
        val before = replaced ?: session.value
        session.update { it.copy(file = FileState.Loading, page = ReconcilePage.Start, sheet = null) }
        parsing?.cancel()
        parsing = viewModelScope.launch {
            val parsed = withContext(parseDispatcher) {
                runCatching { StatementParser.parse(name, bytes.decodeToString()) }.getOrNull()
            }
            val file = when (parsed) {
                null -> FileState.Failed(FileError.Unreadable)
                is StatementParseResult.Failed -> FileState.Failed(FileError.NoTable)
                is StatementParseResult.Parsed -> FileState.Loaded(parsed.statement)
            }
            // Not loading any more: everything was forgotten meanwhile.
            if (session.value.file != FileState.Loading) return@launch
            replace(before) {
                session.update {
                    it.copy(
                        // Pinned here: an account added or renamed later does not take the statement over.
                        accountId = ui.value.selectedAccountId ?: it.accountId,
                        file = file, ignored = emptySet(), kept = emptySet(), showAllMatched = false, showMatched = false,
                        tab = ReconcileTab.MissingApp,
                    )
                }
            }
        }
    }

    fun pickedFile(name: String, bytes: ByteArray) = pickedFile(name, bytes) { _, change -> change() }

    /** The system chooser could not give the file. */
    fun pickFailed() {
        parsing?.cancel()
        session.update { it.copy(file = FileState.Failed(FileError.Unreadable)) }
    }

    fun compare() {
        if (!ui.value.canCompare) return
        val account = ui.value.selectedAccountId
        session.update {
            val shown = it.copy(page = ReconcilePage.Result, sheet = null)
            // The account of the session is gone: the one on the screen starts without its decisions.
            if (it.accountId == account) {
                shown
            } else {
                shown.copy(accountId = account, ignored = emptySet(), kept = emptySet(), showAllMatched = false, showMatched = false)
            }
        }
    }

    fun back() = session.update { it.copy(page = ReconcilePage.Start, sheet = null) }

    fun selectTab(tab: ReconcileTab) = session.update { it.copy(tab = tab) }

    fun showAllMatched() = session.update { it.copy(showAllMatched = true) }

    fun openRow(index: Int) = session.update { it.copy(sheet = SheetTarget.Row(index)) }

    fun openOperation(id: OperationId) = session.update { it.copy(sheet = SheetTarget.Operation(id)) }

    fun closeSheet() = session.update { it.copy(sheet = null) }

    fun ignoreRow(index: Int) {
        session.update { it.copy(ignored = it.ignored + index, sheet = null) }
        send(ReconcileMessage(ReconcileTexts.MESSAGE_ROW_HIDDEN, UndoAction.Unignore(index)))
    }

    fun keep(id: OperationId) {
        session.update { it.copy(kept = it.kept + id, sheet = null) }
        send(ReconcileMessage(ReconcileTexts.MESSAGE_KEPT, UndoAction.Unkeep(id)))
    }

    /**
     * The route of the entry form filled from the row: the account, the kind by the sign, the amount in the card
     * currency, the date of the operation, the payee text as the comment and the purchase amount of a foreign row.
     * `null` when the row or the account is gone.
     */
    fun addAsOperation(rowIndex: Int): OperationEditorRoute? {
        val statement = (session.value.file as? FileState.Loaded)?.statement ?: return null
        val row = statement.rows.firstOrNull { it.index == rowIndex } ?: return null
        val accountId = ui.value.selectedAccountId ?: return null
        session.update { it.copy(sheet = null) }
        return OperationEditorRoute(
            prefillAccountId = accountId.value.toString(),
            prefillKind = if (row.amount.amountMinor < 0) "EXPENSE" else "INCOME",
            prefillAmountMinor = abs(row.amount.amountMinor),
            prefillDate = row.operationDate.toString(),
            prefillComment = row.displayName.ifEmpty { null },
            prefillOriginalAmountMinor = row.original?.amountMinor,
            prefillOriginalCurrency = row.original?.currency?.value,
        )
    }

    /** The action of the snackbar «Вернуть». */
    fun undo(action: UndoAction) {
        when (action) {
            is UndoAction.Unignore -> session.update { it.copy(ignored = it.ignored - action.index) }
            is UndoAction.Unkeep -> session.update { it.copy(kept = it.kept - action.id) }
            is UndoAction.Restore -> change {
                try {
                    operations.takeBack(action.deleted, recurring)
                } catch (refused: UndoRefused) {
                    send(ReconcileMessage(refused.text))
                }
            }
        }
    }

    /** Sets the amount of the operation, on this account, to the amount of the row; nothing else of the operation changes. */
    fun linkAndFix(rowIndex: Int, operationId: OperationId) {
        val statement = (session.value.file as? FileState.Loaded)?.statement ?: return
        val row = statement.rows.firstOrNull { it.index == rowIndex } ?: return
        val accountId = ui.value.selectedAccountId ?: return
        session.update { it.copy(sheet = null) }
        change {
            val operation = operations.observeOperation(operationId).first() ?: throw DomainException.NotFound("operation", "-")
            val currencies = accounts.observeAccounts(includeArchived = true).first().associate { it.id to it.currency }
            val details = withAmount(operation.details, accountId, abs(row.amount.amountMinor), currencies)
                ?: throw DomainException.InvalidInput("The operation is not on the account")
            operations.update(operationId, operation.toInput(details))
        }
    }

    fun deleteOperation(id: OperationId) {
        session.update { it.copy(sheet = null) }
        change {
            val deleted = operations.deleteAll(setOf(id)).singleOrNull() ?: throw DomainException.NotFound("operation", "-")
            send(ReconcileMessage(ReconcileTexts.MESSAGE_DELETED, UndoAction.Restore(deleted)))
        }
    }

    /** Moves the operation's side of this account to [target]; only an account of the same currency is meaningful. */
    fun moveToAccount(id: OperationId, target: AccountId) {
        val accountId = ui.value.selectedAccountId ?: return
        session.update { it.copy(sheet = null) }
        change {
            val operation = operations.observeOperation(id).first() ?: throw DomainException.NotFound("operation", "-")
            val details = withAccount(operation.details, accountId, target)
                ?: throw DomainException.InvalidInput("The operation is not on the account")
            operations.update(id, operation.toInput(details))
        }
    }

    /** «Отметить в ленте»: the matched operations that have no mark yet get it. */
    fun markMatched() {
        val ids = ui.value.result?.matched?.pendingIds.orEmpty()
        if (ids.isEmpty()) return
        change { operations.markReconciled(ids) }
    }

    /** A file still being read is given up with the screen: the kept session goes back to what it had. */
    override fun onCleared() {
        val before = replaced ?: return
        session.update {
            // Another account chosen meanwhile: the earlier statement comes back, not as its result.
            val page = if (it.accountId == before.accountId) before.page else ReconcilePage.Start
            if (it.file == FileState.Loading) it.copy(file = before.file, page = page) else it
        }
    }

    private fun send(message: ReconcileMessage) {
        messageChannel.trySend(message)
    }

    private fun change(action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
            } catch (_: DomainException) {
                send(ReconcileMessage(ReconcileTexts.MESSAGE_FAILED))
            }
        }
    }

    private fun Operation.toInput(details: OperationDetails) = OperationInput(date, details, comment, tagIds)
}
