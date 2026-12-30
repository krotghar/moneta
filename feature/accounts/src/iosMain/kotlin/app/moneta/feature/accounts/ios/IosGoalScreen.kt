package app.moneta.feature.accounts.ios

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.ios.ActionRow
import app.moneta.core.designsystem.ios.CapsuleButton
import app.moneta.core.designsystem.ios.FieldKeyboard
import app.moneta.core.designsystem.ios.FieldRow
import app.moneta.core.designsystem.ios.FormColumn
import app.moneta.core.designsystem.ios.FormGroup
import app.moneta.core.designsystem.ios.Haptics
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.ValueRow
import app.moneta.core.model.account.goal.GoalState
import app.moneta.core.model.account.goal.SavingsGoalId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.feature.accounts.editor.GroupedAmountTransformation
import app.moneta.feature.accounts.goals.AccountGoalsUi
import app.moneta.feature.accounts.goals.AccountGoalsViewModel
import app.moneta.feature.accounts.goals.GoalForm
import app.moneta.feature.accounts.goals.GoalTexts
import app.moneta.feature.accounts.goals.GoalWrite
import app.moneta.feature.accounts.goals.GoalsSheet
import app.moneta.feature.accounts.goals.goalOf
import app.moneta.feature.accounts.goals.over
import app.moneta.core.designsystem.format.currencySymbol
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import org.koin.core.Koin
import org.koin.core.parameter.parametersOf
import kotlin.uuid.Uuid

/** What the sheet of a goal asks of the native shell; both leave the sheet. */
interface IosGoalNavigator : IosFormNavigator {
    /** «Пополнить»: a transfer to the account for this goal. */
    fun topUp(goalId: String)

    /** «Переложить»: money of this goal to another one. */
    fun moveOut(goalId: String)

    /** The goal is to be closed or opened, but the form was changed; the answer «да» is [IosGoalScreen.setClosed]. */
    fun askClosing(closed: Boolean)
}

private const val NO_DATE = "без срока"

/** A goal of an account: the form, what is saved and what can be done; [goalId] is `null` for a new one. */
class IosGoalScreen(koin: Koin, accountId: String, private val goalId: String?, private val navigator: IosGoalNavigator) : IosAccountsPage(sheet = true) {
    private val model: AccountGoalsViewModel = keep("goals", koin.get { parametersOf(accountId(accountId)) })
    private val id = goalId?.let { SavingsGoalId(Uuid.parse(it)) }
    private var saving by mutableStateOf(false)

    init {
        scope.launch { model.messages.collect(navigator::showMessage) }
        scope.launch {
            model.results.collect { written ->
                saving = false
                if (written) {
                    Haptics.success()
                    navigator.close()
                }
            }
        }
    }

    private val AccountGoalsUi.current: GoalForm get() = goalOf(id)?.let { GoalForm.of(it, account.currency) } ?: GoalForm()

    /** What is typed over the goal as the family has it now. */
    private fun typed(ui: AccountGoalsUi): GoalForm = model.sheetInput.form.value.over(model.sheetInput.opened.value, ui.current)

    /** Without what is typed in the form. */
    fun setClosed(closed: Boolean) {
        if (id != null) submit(GoalWrite.Close(id, closed))
    }

    private fun changeClosed(ui: AccountGoalsUi, closed: Boolean) {
        if (typed(ui) != ui.current) navigator.askClosing(closed) else setClosed(closed)
    }

    private fun submit(write: GoalWrite) {
        if (saving) return
        saving = true
        model.submit(write)
    }

    /** ✓ of the bar. */
    fun save() {
        val ui = model.state.value ?: return
        val valid = typed(ui).validate(ui.account.currency) as? GoalForm.Result.Valid ?: return
        submit(if (id == null) GoalWrite.Create(valid.input) else GoalWrite.Update(id, valid.input))
    }

    @Composable
    override fun Content() {
        val state by model.state.collectAsState()
        val ui = state ?: return
        val goal = ui.goals.goals.firstOrNull { it.goal.id == id }
        LaunchedEffect(Unit) { model.openSheet(GoalsSheet.Form(id)) }
        if (id != null && goal == null) {
            LaunchedEffect(Unit) { if (!saving) navigator.close() }
            return
        }
        if (model.sheetInput.sheet == null) return
        val form = typed(ui)
        val bar = IosFormBar(
            title = if (id == null) "Новая цель" else "Цель",
            canSave = form.validate(ui.account.currency) is GoalForm.Result.Valid,
            edited = form != ui.current,
            saving = saving,
        )
        LaunchedEffect(bar) { navigator.showForm(bar) }
        FormColumn(link) {
            Fields(ui, form)
            if (goal != null) Saved(ui, goal)
        }
    }

    @Composable
    private fun Fields(ui: AccountGoalsUi, form: GoalForm) {
        val currency = ui.account.currency
        fun set(change: GoalForm.() -> GoalForm) {
            val now = model.state.value ?: ui
            model.sheetInput.form.value = typed(now).change()
            model.sheetInput.opened.value = now.current
        }
        FormGroup(
            { FieldRow("Название", form.name, { set { copy(name = it) } }, takesFocus = id == null) },
            {
                FieldRow(
                    "Сумма, ${currencySymbol(currency)}", form.amount, { set { copy(amount = it) } }, placeholder = "0", keyboard = FieldKeyboard.Decimal,
                    transformation = GroupedAmountTransformation, wrong = form.amount.isNotBlank() && (form.amountMinor(currency) ?: 0) <= 0,
                )
            },
            {
                ValueRow("К какому сроку", form.date?.let(RuDates::dayMonthYear) ?: NO_DATE, {
                    val shown = form.date ?: ui.today
                    // A date that has passed stays as it is until another one is chosen.
                    navigator.openDate(
                        IosDateRequest("К какому сроку", shown.year, shown.month.ordinal + 1, shown.day, minOf(ui.today, shown).toString(), NO_DATE) { day ->
                            set { copy(date = day?.let { LocalDate(it.year, it.month, it.day) }) }
                        },
                    )
                })
            },
        )
    }

    @Composable
    private fun Saved(ui: AccountGoalsUi, goal: GoalState) {
        val currency = ui.account.currency
        val goalId = goal.goal.id
        val closed = goal.goal.closedAt != null
        val hasMoves = ui.moves.any { it.goalId == goalId }
        FormGroup(
            { ValueRow("Накоплено", text(goal.savedMinor, currency)) },
            { ValueRow("Осталось", text((goal.goal.targetMinor - goal.savedMinor).coerceAtLeast(0), currency)) },
        )
        if (!closed) CapsuleButton("Пополнить", { navigator.topUp(goalId.value.toString()) }, Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp), wide = true)
        FormGroup(
            if (!closed && goal.savedMinor > 0) ({ ActionRow("Переложить") { navigator.moveOut(goalId.value.toString()) } }) else null,
            when {
                closed -> ({ ActionRow("Открыть снова") { changeClosed(ui, false) } })
                goal.savedMinor <= 0L && hasMoves -> ({ ActionRow("Закрыть цель") { changeClosed(ui, true) } })
                !hasMoves -> ({ ActionRow("Удалить", destructive = true) { submit(GoalWrite.Delete(goalId)) } })
                else -> null
            },
        )
        val history = GoalTexts.history(ui.moves, ui.operations, goal, currency)
        if (history.isNotEmpty()) {
            val income = IosTheme.colors.income
            FormGroup(
                *history.map { line -> (@Composable { ValueRow(line.title, line.amount, subtitle = line.date, valueColor = if (line.amount.startsWith("+")) income else IosTheme.colors.label) }) }.toTypedArray(),
                title = "Движения",
            )
        }
    }

    private fun text(minor: Long, currency: CurrencyCode) = formatAmount(Money(minor, currency), AmountSign.Auto)
}
