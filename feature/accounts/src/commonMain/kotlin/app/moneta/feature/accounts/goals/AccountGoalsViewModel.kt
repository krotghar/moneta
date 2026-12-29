package app.moneta.feature.accounts.goals

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.designsystem.undo.UndoRefused
import app.moneta.core.designsystem.undo.undoOnlyIf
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
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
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

    /** The goal [form] was typed over: fields equal to it follow the goal as the family has it now. */
    val opened = mutableStateOf(GoalForm())

    /** The date of the goal form as typed, `null` while it was not touched. */
    val dateText = mutableStateOf<String?>(null)

    /** The field the last save of a card was refused for, and why. */
    val refused = mutableStateOf<Pair<String, String>?>(null)

    /** Closing the sheet would lose something typed in it. */
    val typed: Boolean
        get() = form.value != opened.value || (splitTexts.values + takeBackTexts.values).any { it.isNotBlank() }

    /** Opens [next] (`null` closes) with a fresh input: [initialForm] for the goal form. */
    fun open(next: GoalsSheet?, initialForm: GoalForm) {
        if (next == sheet) return
        sheet = next
        form.value = initialForm
        opened.value = initialForm
        dateText.value = null
        refused.value = null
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
    private val resultChannel = Channel<Boolean>(Channel.BUFFERED)

    /** True while a [submit] writes. */
    var writing = false
        private set

    /** The card closes after a write; a key that lands before it has must not write again. */
    private var submitted = false

    /** One answer per [submit]: whether it was written. */
    val results: Flow<Boolean> = resultChannel.receiveAsFlow()

    private val ledgerFlow: Flow<Pair<AccountGoals, LocalDate>?> = combine(
        accountFlow,
        today.observeToday().flatMapLatest { day -> accounts.observeBalances(asOf = day).map { day to it } },
        operations.observeOperations(OperationFilter(accountId = accountId)),
        goals.observeGoals(),
        goals.observeMoves(),
    ) { account, (day, balances), operationList, goalList, moveList ->
        if (account == null) return@combine null
        val own = goalList.filter { it.accountId == accountId }
        val ids = own.map { it.id }.toSet()
        val balance = balances.firstOrNull { it.accountId == accountId }?.balance ?: account.startBalance
        val ledger = GoalLedger.of(
            accountId, balance.amountMinor, own, moveList.filter { it.goalId in ids }, operationList.associateBy { it.id }, day,
            goalStepMinor(account.currency),
        )
        ledger to day
    }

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

    /** The write of a wide card. A call while it runs or after it went through writes nothing and is answered `false`. */
    fun submit(write: GoalWrite) {
        if (writing || submitted) {
            resultChannel.trySend(false)
            return
        }
        writing = true
        viewModelScope.launch {
            // Leaving the card must not lose the step of a write that went through.
            withContext(NonCancellable) {
                val written = try {
                    val rejection = perform(write)
                    if (rejection != null) messageChannel.send(rejection)
                    rejection == null
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Throwable) {
                    messageChannel.send(SAVE_FAILED)
                    false
                }
                writing = false
                submitted = written
                resultChannel.send(written)
            }
        }
    }

    /** Writes and records the step; the text of a rejection, `null` when written. */
    private suspend fun perform(write: GoalWrite): String? {
        when (write) {
            is GoalWrite.Create -> {
                val id = goals.create(accountId, write.input)
                undo.record("Цель добавлена: ${write.input.name}") {
                    undoOnlyIf(goal(id)?.input() == write.input) { CHANGED_SINCE }
                    goals.delete(id)
                }
            }
            is GoalWrite.Update -> {
                val before = goal(write.id)?.input() ?: return SAVE_FAILED
                goals.update(write.id, write.input)
                if (before != write.input) {
                    undo.record("Цель изменена: ${write.input.name}") {
                        undoOnlyIf(goal(write.id)?.input() == write.input) { CHANGED_SINCE }
                        goals.update(write.id, before)
                    }
                }
            }
            is GoalWrite.Close -> {
                val state = ledger()?.first?.goals?.firstOrNull { it.goal.id == write.id } ?: return SAVE_FAILED
                if (write.closed && state.savedMinor > 0) return GOALS_CHANGED
                goals.setClosed(write.id, write.closed)
                undo.record(if (write.closed) "Цель закрыта: ${state.goal.name}" else "Цель открыта: ${state.goal.name}") {
                    val now = ledger()?.first?.goals?.firstOrNull { it.goal.id == write.id } ?: throw UndoRefused(CHANGED_SINCE)
                    undoOnlyIf((now.goal.closedAt != null) == write.closed) { CHANGED_SINCE }
                    undoOnlyIf(write.closed || now.savedMinor <= 0) { "Не вернуть: на цели уже есть деньги" }
                    goals.setClosed(write.id, !write.closed)
                }
            }
            is GoalWrite.Delete -> {
                val before = goal(write.id) ?: return SAVE_FAILED
                goals.delete(write.id)
                undo.record("Цель удалена: ${before.name}") {
                    val id = goals.create(accountId, before.input())
                    if (before.closedAt != null) goals.setClosed(id, true)
                }
            }
            is GoalWrite.Move -> {
                val (fresh, day) = ledger() ?: return SAVE_FAILED
                write.check(fresh)?.let { return it }
                if (!fresh.open.map { it.goal.id }.containsAll(write.amounts.keys)) return GOALS_CHANGED
                goals.move(day, write.amounts)
                undo.record(write.text) { takeBack(day, write.amounts) }
            }
        }
        return null
    }

    /** The opposite move of the same date, when the goals still hold what it takes out of them. */
    private suspend fun takeBack(date: LocalDate, amounts: Map<SavingsGoalId, Long>) {
        val states = checkNotNull(ledger()).first.open.associateBy { it.goal.id }
        undoOnlyIf(amounts.all { (id, amount) -> states[id]?.let { amount <= 0 || it.savedMinor >= amount } == true }) {
            "Не вернуть: деньги цели с тех пор изменились"
        }
        goals.move(date, amounts.mapValues { -it.value })
    }

    private suspend fun ledger(): Pair<AccountGoals, LocalDate>? = ledgerFlow.first()

    private suspend fun goal(id: SavingsGoalId): SavingsGoal? = goals.observeGoals().first().firstOrNull { it.id == id }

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
        const val CHANGED_SINCE = "Не вернуть: цель с тех пор изменили"
    }
}
