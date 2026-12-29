package app.moneta.feature.accounts.ios

import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import app.moneta.feature.accounts.AMD
import app.moneta.feature.accounts.card.AccountCardUiState
import app.moneta.feature.accounts.card.CardPlan
import app.moneta.feature.accounts.depositAmdOffBudget
import app.moneta.feature.accounts.logic.AccountForm
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

private const val NB = "\u00A0"

/** 10 % once a year, with no term. */
private val yearly = depositAmdOffBudget.copy(
    loanTerms = depositAmdOffBudget.loanTerms!!.copy(
        interestRatePercent = FixedDecimal.parse("10"),
        startDate = LocalDate(2025, 6, 15), periodCount = null, periodUnit = null, capitalization = false, payoffStep = 1, payoffUnit = PeriodUnit.YEAR,
    ),
)
private val expanded = AccountCardUiState.Content(
    account = yearly,
    balance = Money(10_000_000, AMD),
    convertedBalance = null,
    subtitle = "",
    hasOperations = false,
    operations = emptyList(),
    planned = null,
    hasMore = false,
    t13Note = null,
    confirmBudgetChange = null,
    editing = false,
    form = AccountForm.of(yearly),
    plan = CardPlan.Deposit(goal = null, accruals = emptyList(), expanded = true),
    today = LocalDate(2026, 12, 29),
)

class IosAccountTest {

    @Test
    fun `WHEN a deposit without a term pays once a year EXPECT four payments told apart by the year`() {
        // Prepare
        val expected = listOf("Проценты 15 июня", "15 июня 2028", "15 июня 2029", "15 июня 2030").map { it to "≈${NB}10\u2006\u2060000$NB֏" }

        // Do
        val actual = iosAccountCard(expanded, goals = null, closedOpen = false).filterIsInstance<IosCardItem.Line>().drop(1).map { it.title to it.value }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the payments of a deposit are unfolded EXPECT no two rows with one key`() {
        // Do
        val keys = iosAccountCard(expanded, goals = null, closedOpen = false).map { it.key }
        val expected = keys.distinct()
        val actual = keys

        // Check
        assertEquals(expected, actual)
    }
}
