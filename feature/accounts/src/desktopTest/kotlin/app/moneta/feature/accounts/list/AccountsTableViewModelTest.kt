package app.moneta.feature.accounts.list

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.feature.accounts.WideStand
import app.moneta.feature.accounts.december
import app.moneta.feature.accounts.logic.Turnover
import app.moneta.feature.accounts.standToday
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class AccountsTableViewModelTest {
    private val stand = WideStand()

    @AfterTest
    fun tearDown() = stand.close()

    private class Ids(val card: AccountId, val cash: AccountId, val usd: AccountId)

    private val november = LocalDate(2026, 11, 30)

    private fun seed(): Ids = stand.run {
        val card = stand.account("Карта", start = 1_000_000)
        val cash = stand.account("Наличные", start = 50_000)
        val usd = stand.account("Доллары", start = 10_000, currency = "USD")
        val person: PayeeId = stand.koin.get<PayeeRepository>().create("Арам")
        stand.add(november, OperationDetails.Expense(card, 7_000, null, null))
        stand.add(december(1), OperationDetails.Income(card, 300_000, null, null))
        stand.add(december(2), OperationDetails.Expense(card, 40_000, null, null))
        stand.add(december(3), OperationDetails.Transfer(card, 20_000, cash, 20_000, null))
        stand.add(december(4), OperationDetails.Transfer(card, 38_750, usd, 100, null))
        stand.add(december(5), OperationDetails.Debt(cash, 5_000, DebtDirection.GIVEN, person))
        stand.add(standToday, OperationDetails.Debt(cash, 2_000, DebtDirection.RECEIVED, person))
        stand.add(december(31), OperationDetails.Expense(card, 999_999, null, null))
        Ids(card, cash, usd)
    }

    private fun turnover(): Map<AccountId, Turnover> {
        val viewModel = AccountsTableViewModel(stand.accounts, stand.operations, { stand.day })
        return stand.run { viewModel.state.filterNotNull().first().turnover }
    }

    @Test
    fun `WHEN month has every kind of operation EXPECT money in and out of each account in its currency`() {
        // Prepare
        val ids = seed()
        val expected = mapOf(
            ids.card to Turnover(300_000, 98_750),
            ids.cash to Turnover(22_000, 5_000),
            ids.usd to Turnover(100, 0),
        )

        // Do
        val actual = turnover()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN turnover is added to the balance of the last month EXPECT the balance of today`() {
        // Prepare
        val ids = seed()
        val all = listOf(ids.card, ids.cash, ids.usd)
        val expected = stand.run { all.map { stand.balance(it, standToday).amountMinor } }

        // Do
        val turnover = turnover()
        val actual = stand.run {
            all.map { stand.balance(it, november).amountMinor + turnover.getValue(it).inMinor - turnover.getValue(it).outMinor }
        }

        // Check
        assertEquals(expected, actual)
    }
}
