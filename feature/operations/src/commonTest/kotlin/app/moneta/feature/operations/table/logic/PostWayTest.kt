package app.moneta.feature.operations.table.logic

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.recurring.PlannedOccurrence
import app.moneta.feature.operations.feed.USD
import app.moneta.feature.operations.feed.cardId
import app.moneta.feature.operations.feed.usdCard
import app.moneta.feature.operations.feed.usdCardId
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

private val now = LocalDate(2026, 12, 26)
private val thisMonth = LocalDate(2026, 12, 28)

class PostWayTest {

    private fun way(details: OperationDetails, date: LocalDate = thisMonth, goalAccounts: Set<AccountId> = emptySet()): PostWay =
        PostWay.of(PlannedOccurrence(monthlyRule.copy(details = details), date), tableAccounts, now, goalAccounts)

    @Test
    fun `WHEN payment is of this month EXPECT it posted at once`() {
        // Prepare
        val expected = listOf<PostWay>(PostWay.Now, PostWay.Now, PostWay.Now)

        // Do
        val actual = listOf(LocalDate(2026, 12, 1), now, LocalDate(2026, 12, 31)).map { way(monthlyRule.details, it) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payment is of a past month EXPECT the date asked`() {
        // Prepare
        val expected = listOf<PostWay>(
            PostWay.AskDate(now, LocalDate(2026, 11, 30)),
            PostWay.AskDate(now, LocalDate(2025, 12, 28)),
        )

        // Do
        val actual = listOf(LocalDate(2026, 11, 30), LocalDate(2025, 12, 28)).map { way(monthlyRule.details, it) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payment is of a coming month EXPECT the form`() {
        // Prepare
        val expected: PostWay = PostWay.Form

        // Do
        val actual = way(monthlyRule.details, LocalDate(2027, 1, 1))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payment is a transfer between currencies EXPECT the form in any month`() {
        // Prepare
        val expected = listOf<PostWay>(PostWay.Form, PostWay.Form)

        // Do
        val actual = listOf(thisMonth, LocalDate(2026, 11, 28)).map { way(exchange.details, it) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount is converted from another currency EXPECT the form`() {
        // Prepare
        val details = OperationDetails.Expense(cardId, 780_000, null, null, Money(2_000, USD), ConversionSource.CBA)
        val expected: PostWay = PostWay.Form

        // Do
        val actual = way(details)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account of another currency pays in its own currency EXPECT it posted at once`() {
        // Prepare
        val expected: PostWay = PostWay.Now

        // Do
        val actual = way(OperationDetails.Expense(usdCardId, 2_000, null, null))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account of the payment is gone EXPECT the form`() {
        // Prepare
        val occurrence = PlannedOccurrence(monthlyRule, thisMonth)
        val expected: PostWay = PostWay.Form

        // Do
        val actual = PostWay.of(occurrence, listOf(usdCard), now, emptySet())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money goes to an account with open goals EXPECT the form that asks for the goal`() {
        // Prepare
        val expected = listOf(PostWay.Form, PostWay.Now)

        // Do
        val actual = listOf(setOf(depositId), setOf(cashId)).map { way(transferOut.details, goalAccounts = it) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payment is a debt of this month EXPECT it posted at once`() {
        // Prepare
        val expected = listOf<PostWay>(PostWay.Now, PostWay.Now)

        // Do
        val actual = listOf(givenDebt, receivedDebt).map { way(it.details) }

        // Check
        assertEquals(expected, actual)
    }
}
