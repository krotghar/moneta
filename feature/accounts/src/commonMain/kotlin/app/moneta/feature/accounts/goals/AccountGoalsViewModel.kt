package app.moneta.feature.accounts.goals

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.goal.AccountGoals
import app.moneta.core.model.account.goal.GoalLedger
import app.moneta.core.model.account.goal.GoalMove
import app.moneta.core.model.account.goal.SavingsGoal
import app.moneta.core.model.account.goal.SavingsGoalId
import app.moneta.core.model.account.goal.SavingsGoalInput
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.feature.accounts.logic.goalStepMinor
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate

/**
 * The goals of one account (8.7): what the card shows and what its sheets need. [canAdd] — the account is outside the
 * budget, so «+ Цель» is offered; an account in the budget shows only the goals adopted from its old single goal.
 */
internal data class AccountGoalsUi(
    val account: Account,
    val canAdd: Boolean,
    val goals: AccountGoals,
    val block: GoalsBlockUi,
    val moves: List<GoalMove>,
    val operations: Map<OperationId, Operation>,
    val today: LocalDate,
)

internal fun AccountGoalsUi.goalOf(id: SavingsGoalId?): SavingsGoal? =
    id?.let { goalId -> goals.goals.firstOrNull { it.goal.id == goalId }?.goal }

/**
 * The open goal sheet and what is typed in it. Held by the view model, not by the composition: with the card in the
 * detail column of a wide window, narrowing the window drops the column from the composition, and the sheet and its input
 * come back with the width.
 */
internal class GoalsSheetInput {
    var sheet: GoalsSheet? by mutableStateOf(null)
        private set
    val form = mutableStateOf(GoalForm())
    val formError = mutableStateOf<String?>(null)
    val splitTexts = mutableStateMapOf<SavingsGoalId?, String>()
    val takeBackTexts = mutableStateMapOf<SavingsGoalId, String>()

    /** Opens [next] (`null` closes) with a fresh input: [initialForm] for the goal form. */
    fun open(next: GoalsSheet?, initialForm: GoalForm) {
        if (next == sheet) return
        sheet = next
        form.value = initialForm
        formError.value = null
        splitTexts.clear()
        takeBackTexts.clear()
    }
}

/** The goals block of the account card and its sheets: a goal, its form, «Разложить» and «Переложить». */
@OptIn(ExperimentalCoroutinesApi::class)
internal class AccountGoalsViewModel(
    private val accountId: AccountId,
    accounts: AccountRepository,
    operations: OperationRepository,
    private val goals: SavingsGoalRepository,
    private val today: TodaySource,
    private val undo: UndoHistory = UndoHistory(),
) : ViewModel(), GoalsActions {
    private val messageChannel = Channel<String>(Channel.BUFFERED)
    private val accountFlow = accounts.observeAccount(accountId)

    /** null while loading, for a missing account and for an account in the budget without goals. */
    val state: StateFlow<AccountGoalsUi?> = combine(
        accountFlow,
        today.observeToday().flatMapLatest { day -> accounts.observeBalances(asOf = day).map { day to it } },
        operations.observeOperations(OperationFilter(accountId = accountId)),
        goals.observeGoals(),
        goals.observeMoves(),
    ) { account, (day, balances), operationList, goalList, moveList ->
        if (account == null) return@combine null
        val own = goalList.filter { it.accountId == accountId }
        if (account.inBudget && own.isEmpty()) return@combine null
        val ids = own.map { it.id }.toSet()
        val ownMoves = moveList.filter { it.goalId in ids }
        val byId = operationList.associateBy { it.id }
        val balance = balances.firstOrNull { it.accountId == accountId }?.balance ?: account.startBalance
        val ledger = GoalLedger.of(accountId, balance.amountMinor, own, ownMoves, byId, day, goalStepMinor(account.currency))
        AccountGoalsUi(
            account = account,
            canAdd = !account.inBudget,
            goals = ledger,
            block = GoalTexts.block(ledger, account.currency, day),
            moves = ownMoves,
            operations = byId,
            today = day,
        )
    }.onEach { ui -> if (ui != null) closeSheetOfGoneGoal(ui) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    val sheetInput = GoalsSheetInput()

    /** The goal an open sheet is about was deleted (on another device): the sheet has nothing to show. */
    private fun closeSheetOfGoneGoal(ui: AccountGoalsUi) {
        val goalId = when (val sheet = sheetInput.sheet) {
            is GoalsSheet.Goal -> sheet.id
            is GoalsSheet.Form -> sheet.id
            is GoalsSheet.Split -> sheet.source
            GoalsSheet.TakeBack, null -> null
        }
        if (goalId != null && ui.goalOf(goalId) == null) sheetInput.open(null, GoalForm())
    }

    /** Opens a goal sheet over the card, `null` closes it; what was typed in the previous one is dropped. */
    fun openSheet(sheet: GoalsSheet?) {
        val ui = state.value
        val existing = ui?.goalOf((sheet as? GoalsSheet.Form)?.id)
        sheetInput.open(sheet, if (existing != null) GoalForm.of(existing, ui.account.currency) else GoalForm())
    }

    /** Texts for a snackbar: rejected writes. */
    val messages: Flow<String> = messageChannel.receiveAsFlow()

    override fun create(input: SavingsGoalInput) = write { goals.create(accountId, input) }

    override fun update(id: SavingsGoalId, input: SavingsGoalInput) = write { goals.update(id, input) }

    override fun setClosed(id: SavingsGoalId, closed: Boolean) = write { goals.setClosed(id, closed) }

    override fun delete(id: SavingsGoalId) = write { goals.delete(id) }

    /** «Разложить» / «Переложить»: the moves of [GoalSplit.moves], dated today. */
    override fun move(amounts: Map<SavingsGoalId, Long>) {
        if (amounts.isEmpty()) return
        write { goals.move(today.observeToday().first(), amounts) }
    }

    private fun write(action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
            } catch (_: DomainException) {
                messageChannel.send(SAVE_FAILED)
            }
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
        const val SAVE_FAILED = "Не удалось сохранить цель"
    }
}
