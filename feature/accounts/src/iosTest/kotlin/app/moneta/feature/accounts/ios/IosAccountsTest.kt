package app.moneta.feature.accounts.ios

import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.feature.accounts.logic.AccountForm
import app.moneta.feature.accounts.logic.AccountGroup
import app.moneta.feature.accounts.logic.AccountItem
import app.moneta.feature.accounts.logic.AccountsSummary
import app.moneta.feature.accounts.logic.BudgetEquation
import app.moneta.feature.accounts.logic.DebtsGroup
import app.moneta.feature.accounts.schedule.LoanScheduleUi
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private const val NB = "\u00A0"

private fun amd(drams: Long) = Money(drams * 100, AMD)

private val card = AccountItem(
    AccountId(Uuid.parse("00000000-0000-0000-0000-000000000001")), "Карта", "Карта · AMD", "credit_card", amd(500), converted = null, offBudgetLabel = false,
)
private val old = card.copy(id = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000002")), name = "Старая карта", balance = amd(0))
private val equation = BudgetEquation(inEnvelopes = amd(600), free = amd(-100), gap = null, uncategorized = amd(-40), later = amd(150))
private val debts = DebtsGroup(amd(50), amd(0), amd(50), "Арам", "", allSettled = false)
private val summary = AccountsSummary(
    total = amd(500),
    inBudget = AccountGroup(amd(500), listOf(card)),
    offBudget = AccountGroup(amd(0), emptyList()),
    hidden = emptyList(),
    missingRates = emptySet(),
    ratesCaption = null,
    debts = debts,
    budget = equation,
)
private val form = AccountForm.blank(AMD, LocalDate(2026, 12, 29))

class IosAccountsTest {

    @Test
    fun `WHEN money is short and some is put aside EXPECT the parts that add up to the money of the budget`() {
        // Prepare
        val expected = listOf(
            IosAccountsItem.Part("free", "Не хватает", "100$NB֏", alarm = true, last = false),
            IosAccountsItem.Part("envelopes", "В конвертах", "490$NB֏", alarm = false, last = false),
            IosAccountsItem.Part("later", "Отложено на следующие месяцы", "150$NB֏", alarm = false, last = false),
            IosAccountsItem.Part("uncategorized", "Без категории", "−40$NB֏", alarm = false, last = true),
        )

        // Do
        val actual = iosAccounts(summary, gap = null, hiddenOpen = false).filterIsInstance<IosAccountsItem.Part>()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only others owe EXPECT one row of the debts`() {
        // Prepare
        val expected = listOf(IosAccountsItem.Debts("Мне должны", "Мне должны", "Арам", "50$NB֏", RowPlace.Single))

        // Do
        val actual = iosAccounts(summary, gap = null, hiddenOpen = false).filterIsInstance<IosAccountsItem.Debts>()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the hidden accounts are folded EXPECT their count without the rows`() {
        // Prepare
        val withHidden = summary.copy(hidden = listOf(old))
        val expected = 1 to listOf("Карта")

        // Do
        val rows = iosAccounts(withHidden, gap = null, hiddenOpen = false)
        val actual = rows.filterIsInstance<IosAccountsItem.HiddenToggle>().single().count to rows.filterIsInstance<IosAccountsItem.Account>().map { it.item.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there are no accounts EXPECT only the invitation to add one`() {
        // Prepare
        val empty = summary.copy(inBudget = AccountGroup(amd(0), emptyList()), debts = null, budget = null)
        val expected = listOf<IosAccountsItem>(IosAccountsItem.Empty)

        // Do
        val actual = iosAccounts(empty, gap = null, hiddenOpen = false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new account becomes a loan and back EXPECT the number owed and then as it was typed`() {
        // Prepare
        val expected = listOf("-5000" to "5000", "-500" to "-500")

        // Do
        val actual = listOf("5000", "-500").map { typed ->
            val loan = form.copy(startBalance = typed, type = AccountType.LOAN)
            loan.signed(form).startBalance to loan.copy(type = AccountType.CARD).signed(form).startBalance
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN digits are added to the zero of a saved loan EXPECT a debt`() {
        // Prepare
        val saved = form.copy(type = AccountType.LOAN, startBalance = "0,00").let { it.copy(baseline = it) }
        val expected = "-0500000"

        // Do
        val actual = saved.copy(startBalance = "0500000").signed(saved).startBalance

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an account with money is made a loan EXPECT its balance kept above zero`() {
        // Prepare
        val saved = form.copy(startBalance = "5000,00").let { it.copy(baseline = it) }
        val expected = "5000,00"

        // Do
        val actual = saved.copy(type = AccountType.LOAN).signed(saved).startBalance

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the loan is paid EXPECT words instead of an empty table`() {
        // Prepare
        val expected = listOf<IosScheduleItem>(IosScheduleItem.Empty("Платежей не осталось"))

        // Do
        val actual = iosSchedule(LoanScheduleUi("", "", emptyList(), 0, note = null, ahead = null))

        // Check
        assertEquals(expected, actual)
    }
}
