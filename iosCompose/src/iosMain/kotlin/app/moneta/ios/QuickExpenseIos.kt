package app.moneta.ios

import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.DraftChange
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.currencySymbol
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.format.roundToWholeUnits
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.DefaultAccount
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.DefaultAccountPreference
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.feature.widgets.ios.minorOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.yearMonth
import kotlin.coroutines.cancellation.CancellationException
import kotlin.uuid.Uuid

/** An expense asked for by Siri or Shortcuts, not written yet. [left] — of its envelope after it, without a minus when [over]. */
class QuickExpense internal constructor(
    val envelope: String,
    val account: String,
    val amount: String,
    /** The same for a voice: «6400 драмов». */
    val spoken: String,
    val left: String?,
    val over: Boolean,
    /** «Свободно» after it is below zero by this. */
    val lacking: String?,
    internal val input: OperationInput,
)

/** Writes an expense without the screen of the entry: from the default account, today. The callbacks come on the main thread. */
class QuickExpenseIos(private val moneta: MonetaIos) {
    private val koin = moneta.koin

    /** The currency of the account the expense goes from, to ask «Сколько драмов?». */
    fun currency(onReady: (String) -> Unit, onFailed: (String) -> Unit) = run(onFailed) { onReady(spokenAmount(currencySymbol(account(today()).currency))) }

    /** [amount] is in the currency of the account. [onReady] or [onFailed] with a text to show is called once. */
    fun prepare(amount: Double, categoryId: String, onReady: (QuickExpense) -> Unit, onFailed: (String) -> Unit) = run(onFailed) {
        val today = today()
        val category = koin.get<CategoryRepository>().observeCategory(CategoryId(Uuid.parse(categoryId))).first()?.takeIf { !it.archived }
            ?: throw Refused("Нет такого конверта")
        val account = account(today)
        val money = Money(minorOf(amount, CurrencyMinorUnits.of(account.currency)) ?: throw Refused("Сумма не подходит"), account.currency)
        val input = OperationInput(today, OperationDetails.Expense(account.id, money.amountMinor, category.id, null), null, emptySet())
        val draft = if (account.inBudget) koin.get<BudgetService>().observeDraft(today.yearMonth, flowOf(DraftChange(null, input))).first() else null
        val left = draft?.envelope(category.id)?.available?.total
        val free = (draft?.after as? BudgetMonth.Active)?.free?.total
        onReady(
            QuickExpense(
                envelope = category.name,
                account = account.name,
                amount = formatAmount(money, AmountSign.Minus),
                spoken = spokenAmount(formatAmount(money, AmountSign.None, wholeUnits = roundToWholeUnits(money.amountMinor, money.currency) == money.amountMinor)),
                left = left?.let { formatAmount(if (it.amountMinor < 0) -it else it, AmountSign.None) },
                over = left != null && left.amountMinor < 0,
                lacking = free?.takeIf { it.amountMinor < 0 }?.let { formatAmount(-it, AmountSign.None) },
                input = input,
            ),
        )
    }

    fun save(expense: QuickExpense, onSaved: () -> Unit, onFailed: (String) -> Unit) = run(onFailed) {
        koin.get<OperationRepository>().create(expense.input)
        onSaved()
    }

    private suspend fun today(): LocalDate = koin.get<TodaySource>().observeToday().first()

    private suspend fun account(today: LocalDate): Account = DefaultAccount.of(
        koin.get<AccountRepository>().observeAccounts(includeArchived = false).first(),
        koin.get<DefaultAccountPreference>().observe().first(),
        koin.get<OperationRepository>().observeOperations().first(),
        today,
    ) ?: throw Refused("Счетов пока нет")

    private fun run(onFailed: (String) -> Unit, block: suspend () -> Unit) {
        moneta.scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Refused) {
                onFailed(e.text)
            } catch (_: Exception) {
                onFailed("Не записано")
            }
        }
    }

    private class Refused(val text: String) : Exception(text)
}
