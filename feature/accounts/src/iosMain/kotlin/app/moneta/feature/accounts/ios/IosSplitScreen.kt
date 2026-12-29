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
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.ios.ActionRow
import app.moneta.core.designsystem.ios.FieldKeyboard
import app.moneta.core.designsystem.ios.FieldRow
import app.moneta.core.designsystem.ios.FormColumn
import app.moneta.core.designsystem.ios.FormGroup
import app.moneta.core.designsystem.ios.GroupNote
import app.moneta.core.designsystem.ios.Haptics
import app.moneta.core.designsystem.ios.IosHero
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.model.account.goal.AccountGoals
import app.moneta.core.model.account.goal.SavingsGoalId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.feature.accounts.editor.GroupedAmountTransformation
import app.moneta.feature.accounts.goals.AccountGoalsUi
import app.moneta.feature.accounts.goals.AccountGoalsViewModel
import app.moneta.feature.accounts.goals.GoalForm
import app.moneta.feature.accounts.goals.GoalSplit
import app.moneta.feature.accounts.goals.GoalWrite
import app.moneta.feature.accounts.goals.goalAmountText
import app.moneta.feature.accounts.goals.goalOf
import app.moneta.feature.accounts.goals.parseAll
import app.moneta.feature.accounts.goals.unreadKey
import kotlinx.coroutines.launch
import org.koin.core.Koin
import org.koin.core.parameter.parametersOf
import kotlin.uuid.Uuid

/**
 * «Разложить» the money without a goal, «Переложить» out of [source], or «Убрать из целей» with [takeBack], when more is
 * laid out than the account holds.
 */
class IosSplitScreen(koin: Koin, accountId: String, source: String?, private val takeBack: Boolean, private val navigator: IosFormNavigator) :
    IosAccountsPage(sheet = true) {
    private val model: AccountGoalsViewModel = keep("goals", koin.get { parametersOf(accountId(accountId)) })
    private val from = source?.let { SavingsGoalId(Uuid.parse(it)) }
    private val texts get() = model.sheetInput.splitTexts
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

    private fun typed(currency: CurrencyCode): Map<SavingsGoalId?, Long> = parseAll(texts, currency)

    private fun taken(currency: CurrencyCode): Map<SavingsGoalId, Long> =
        buildMap { typed(currency).forEach { (id, amount) -> if (id != null) put(id, amount) } }

    /** Why the amounts do not fit [goals]; `null` when they do. */
    private fun error(goals: AccountGoals, typed: Map<SavingsGoalId?, Long>, taken: Map<SavingsGoalId, Long>, currency: CurrencyCode): String? =
        if (takeBack) GoalSplit.takeBackError(goals, taken, currency) else GoalSplit.error(goals, from, typed, currency)

    private fun moves(currency: CurrencyCode): Map<SavingsGoalId, Long> =
        if (takeBack) GoalSplit.takeBackMoves(taken(currency)) else GoalSplit.moves(from, typed(currency))

    /** ✓ of the bar. */
    fun save() {
        val ui = model.state.value ?: return
        val currency = ui.account.currency
        if (saving || !ready(ui)) return
        val typed = typed(currency)
        val taken = taken(currency)
        saving = true
        val text = if (takeBack) "Убрано из целей" else if (from == null) "Разложено по целям" else "Переложено"
        model.submit(GoalWrite.Move(text, moves(currency)) { error(it, typed, taken, currency) })
    }

    private fun ready(ui: AccountGoalsUi): Boolean {
        val currency = ui.account.currency
        return unreadKey(texts, currency) == null && error(ui.goals, typed(currency), taken(currency), currency) == null && moves(currency).isNotEmpty()
    }

    @Composable
    override fun Content() {
        val state by model.state.collectAsState()
        val ui = state ?: return
        if (from != null && ui.goalOf(from) == null) {
            LaunchedEffect(Unit) { navigator.close() }
            return
        }
        val bar = IosFormBar(
            title = if (takeBack) "Убрать из целей" else if (from == null) "Разложить" else "Переложить",
            canSave = ready(ui),
            edited = texts.values.any { it.isNotBlank() },
            saving = saving,
        )
        LaunchedEffect(bar) { navigator.showForm(bar) }
        FormColumn(link) { if (takeBack) TakeBack(ui) else Split(ui) }
    }

    @Composable
    private fun Split(ui: AccountGoalsUi) {
        val currency = ui.account.currency
        val typed = typed(currency)
        val left = GoalSplit.leftMinor(ui.goals, from, typed)
        val name = ui.goalOf(from)?.name
        IosHero(if (name == null) "Не разложено" else "Осталось в «$name»", money(left, currency), Modifier.padding(top = 8.dp), alarm = left < 0)
        val goals: List<Pair<SavingsGoalId?, String>> = ui.goals.open.filter { it.goal.id != from }.map { it.goal.id to it.goal.name }
        val destinations = if (from == null) goals else goals + (null to "Не разложено")
        destinations.forEach { (key, title) -> Amount(ui, key, title, left + (typed[key] ?: 0L), "Всё сюда") }
        Error(ui)
    }

    @Composable
    private fun TakeBack(ui: AccountGoalsUi) {
        val currency = ui.account.currency
        val taken = taken(currency)
        val over = GoalSplit.overMinor(ui.goals, taken)
        IosHero("Разложено больше, чем на счёте", money(over, currency), Modifier.padding(top = 8.dp), alarm = over > 0)
        ui.goals.open.filter { it.savedMinor > 0 }.forEach { held ->
            val id = held.goal.id
            Amount(ui, id, held.goal.name, minOf(held.savedMinor, over + (taken[id] ?: 0L)), "Убрать отсюда")
        }
        Error(ui)
    }

    @Composable
    private fun Error(ui: AccountGoalsUi) {
        val currency = ui.account.currency
        error(ui.goals, typed(currency), taken(currency), currency)?.let { GroupNote(it, color = IosTheme.colors.red) }
    }

    /** The field of a goal; [fill] — what the button under it puts there. */
    @Composable
    private fun Amount(ui: AccountGoalsUi, key: SavingsGoalId?, title: String, fill: Long, fillText: String) {
        val currency = ui.account.currency
        val text = texts[key].orEmpty()
        val saved = ui.goals.goals.firstOrNull { it.goal.id == key }?.savedMinor
        FormGroup(
            {
                FieldRow(
                    title, text, { texts[key] = it }, placeholder = "0", keyboard = FieldKeyboard.Decimal, transformation = GroupedAmountTransformation,
                    wrong = text.isNotBlank() && GoalForm.parseMinor(text, currency) == null, subtitle = saved?.let { "в цели ${money(it, currency)}" },
                )
            },
            if (fill > 0 && fill != GoalForm.parseMinor(text, currency)) ({ ActionRow(fillText) { texts[key] = goalAmountText(fill, currency) } }) else null,
        )
    }

    private fun money(minor: Long, currency: CurrencyCode) = formatAmount(Money(minor, currency), AmountSign.Auto)
}
