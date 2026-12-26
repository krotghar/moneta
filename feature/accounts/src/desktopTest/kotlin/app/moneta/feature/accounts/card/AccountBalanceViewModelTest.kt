package app.moneta.feature.accounts.card

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.operation.OperationDetails
import app.moneta.feature.accounts.WideStand
import app.moneta.feature.accounts.december
import app.moneta.feature.accounts.standToday
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class AccountBalanceViewModelTest {
    private val stand = WideStand()

    @AfterTest
    fun tearDown() = stand.close()

    private fun card(opened: LocalDate = LocalDate(2026, 1, 1)): AccountId =
        stand.run { stand.account("Карта", start = 1_000, opened = opened) }

    private fun spend(id: AccountId, date: LocalDate, amount: Long = 100) =
        stand.run { stand.add(date, OperationDetails.Expense(id, amount, null, null)) }

    private fun history(id: AccountId): BalanceHistory {
        val viewModel = AccountBalanceViewModel(id, stand.accounts, stand.operations, { stand.day })
        return stand.run { viewModel.state.filterNotNull().first() }
    }

    @Test
    fun `WHEN history is built EXPECT thirteen points with the balance of today last`() {
        // Prepare
        val id = card()
        spend(id, standToday)
        val expected = 13 to BalancePoint(standToday, stand.run { stand.balance(id, standToday).amountMinor })

        // Do
        val points = history(id).points
        val actual = points.size to points.last()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation is dated in the past EXPECT the points from its date changed`() {
        // Prepare
        val id = card()
        spend(id, december(1))
        val expected = listOf(1_000L, 900L, 900L)

        // Do
        val actual = history(id).points.filter { it.date in LocalDate(2026, 11, 28)..standToday }.map { it.minor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation is in the future EXPECT no point changed`() {
        // Prepare
        val id = card()
        spend(id, december(31))
        val expected = List(13) { 1_000L }

        // Do
        val actual = history(id).points.map { it.minor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account is opened lately and has no earlier operation EXPECT no points before it`() {
        // Prepare
        val id = card(opened = december(1))
        val expected = listOf(december(12), standToday)

        // Do
        val actual = history(id).points.map { it.date }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an operation is older than the opening of the account EXPECT points from the operation`() {
        // Prepare
        val id = card(opened = december(20))
        spend(id, LocalDate(2026, 11, 1))
        val expected = LocalDate(2026, 11, 14)

        // Do
        val actual = history(id).points.first().date

        // Check
        assertEquals(expected, actual)
    }
}
