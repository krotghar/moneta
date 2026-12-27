package app.moneta.feature.accounts.preview

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.goal.SavingsGoalId
import app.moneta.core.model.account.goal.SavingsGoalInput
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.feature.accounts.editor.AccountEditorViewModel
import app.moneta.feature.accounts.editor.EditAccountCard
import app.moneta.feature.accounts.editor.NewAccountCard
import app.moneta.feature.accounts.goals.GoalFormCard
import app.moneta.feature.accounts.goals.GoalSplitCard
import app.moneta.feature.accounts.goals.AccountGoalsViewModel
import app.moneta.feature.accounts.list.AccountsDetail
import app.moneta.feature.accounts.list.AccountsScreen
import app.moneta.feature.accounts.logic.AccountForm
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import org.koin.core.Koin
import org.koin.compose.getKoin
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

private val blank = AccountForm.blank(CurrencyCode("AMD"), PREVIEW_TODAY)

/** The forms of the card: what the lists of the other previews do not open. */
internal fun formPreviews(): List<PreviewScreen> = listOf(1280 to 800, 1440 to 800, 1920 to 1080).flatMap { (width, height) ->
    listOf(
        form(width, height, "new-card", AccountsDetail.New(AccountType.CARD)),
        form(width, height, "new-deposit", AccountsDetail.New(AccountType.DEPOSIT)),
        form(width, height, "new-loan", AccountsDetail.New(AccountType.LOAN), prepare = { koin, _ -> typeLoan(koin) }),
        form(width, height, "new-error", AccountsDetail.New(AccountType.LOAN), prepare = { koin, _ -> saveEmptyLoan(koin) }),
        form(width, height, "new-question", AccountsDetail.New(AccountType.LOAN), leaves = true, prepare = { koin, _ -> typeLoan(koin) }),
        card(width, height, "edit-deposit") { AccountsDetail.Edit(it.deposit.value.toString()) },
        card(width, height, "edit-loan") { AccountsDetail.Edit(it.loan.value.toString()) },
        card(width, height, "goal-new") { AccountsDetail.GoalForm(it.deposit.value.toString()) },
        goalScreen(width, height, "goal") { account, goal -> AccountsDetail.Goal(account, goal) },
        goalScreen(width, height, "goal-edit") { account, goal -> AccountsDetail.GoalForm(account, goal) },
        goalScreen(width, height, "split", typed = "150000") { account, _ -> AccountsDetail.Split(account) },
        goalScreen(width, height, "move", typed = "12абв") { account, goal -> AccountsDetail.Split(account, goal) },
    )
} + narrowCards()

/** The forms in a card of 296, the narrowest there is, tall enough to show them whole. */
private fun narrowCards(): List<PreviewScreen> = listOf(
    narrow("loan", { koin, _ -> typeLoan(koin) }) { NewAccountCard(AccountType.LOAN, {}, {}) },
    narrow("deposit", { _, _ -> }) { NewAccountCard(AccountType.DEPOSIT, {}, {}) },
    narrow("card", { _, _ -> }) { NewAccountCard(AccountType.CARD, {}, {}) },
    narrow("edit-loan", ::seedGoals) { EditAccountCard(it.loan.value.toString(), {}, {}, {}) },
    narrow("edit-deposit", ::seedGoals) { EditAccountCard(it.deposit.value.toString(), {}, {}, {}) },
    narrow("goal-edit", ::seedGoals) { ids -> WithGoalId { GoalFormCard(ids.deposit.value.toString(), it, {}) } },
    narrow("split", ::seedGoals) { GoalSplitCard(it.deposit.value.toString(), null, {}) },
)

private fun narrow(name: String, prepare: suspend (Koin, PreviewIds) -> Unit, content: @Composable (PreviewIds) -> Unit) =
    PreviewScreen("form-296-$name", 1280, 1500, wide = true, prepare = prepare) { _, ids ->
        Box(Modifier.width(296.dp).fillMaxHeight()) { content(ids) }
    }

@Composable
private fun WithGoalId(content: @Composable (String) -> Unit) = WithGoal(getKoin(), content)

private fun form(
    width: Int,
    height: Int,
    name: String,
    detail: AccountsDetail,
    leaves: Boolean = false,
    prepare: suspend (Koin, PreviewIds) -> Unit = { _, _ -> },
) = PreviewScreen("form-$width-$name", width, height, wide = true, leaves = leaves, prepare = prepare) { _, _ ->
    AccountsScreen(PreviewNavigator, initialDetail = detail)
}

private fun card(width: Int, height: Int, name: String, detail: (PreviewIds) -> AccountsDetail) =
    PreviewScreen("form-$width-$name", width, height, wide = true, prepare = ::seedGoals) { _, ids ->
        AccountsScreen(PreviewNavigator, initialDetail = detail(ids))
    }

private fun goalScreen(
    width: Int,
    height: Int,
    name: String,
    typed: String? = null,
    detail: (account: String, goal: String) -> AccountsDetail,
) = PreviewScreen(
    "form-$width-$name",
    width,
    height,
    wide = true,
    prepare = { koin, ids ->
        seedGoals(koin, ids)
        if (typed != null) typeSplit(koin, typed)
    },
) { koin, ids -> WithGoal(koin) { AccountsScreen(PreviewNavigator, initialDetail = detail(ids.deposit.value.toString(), it)) } }

@Composable
private fun WithGoal(koin: Koin, content: @Composable (String) -> Unit) {
    val goal by produceState<SavingsGoalId?>(null) { value = koin.get<SavingsGoalRepository>().observeGoals().first().first().id }
    goal?.let { content(it.value.toString()) }
}

private suspend fun seedGoals(koin: Koin, ids: PreviewIds) {
    val goals = koin.get<SavingsGoalRepository>()
    val trip = goals.create(ids.deposit, SavingsGoalInput("Отпуск", amd(1_500_000), LocalDate(2027, 6, 1)))
    goals.create(ids.deposit, SavingsGoalInput("Ремонт", amd(800_000), null))
    goals.move(LocalDate(2026, 11, 20), mapOf(trip to amd(900_000)))
}

/** The text of the first destination of «Разложить» or «Переложить». */
private suspend fun typeSplit(koin: Koin, text: String) {
    val target = koin.get<SavingsGoalRepository>().observeGoals().first().last().id
    koin.loadModules(
        listOf(
            module {
                viewModel { (accountId: AccountId) ->
                    AccountGoalsViewModel(accountId, get(), get(), get(), get(), get()).also { it.sheetInput.splitTexts[target] = text }
                }
            },
        ),
    )
}

private fun typeLoan(koin: Koin) {
    val initial = blank.copy(type = AccountType.LOAN)
    val typed = initial.copy(
        name = "Кредит на машину",
        loanAmount = "3000000",
        rate = "14",
        issued = YearMonth(2024, 9),
        termMonths = "60",
        payDay = 20,
    )
    loadEditor(koin) { it.draft.edit(typed, initial) }
}

private fun saveEmptyLoan(koin: Koin) {
    val initial = blank.copy(type = AccountType.LOAN)
    val typed = initial.copy(name = "Кредит на машину", rate = "четырнадцать", issued = YearMonth(2024, 9))
    loadEditor(koin) {
        it.draft.edit(typed, initial)
        it.saveInCard(typed)
    }
}

private fun loadEditor(koin: Koin, setUp: (AccountEditorViewModel) -> Unit) {
    koin.loadModules(listOf(module { viewModel { AccountEditorViewModel(get(), get(), get(), get(), get()).also(setUp) } }))
}
