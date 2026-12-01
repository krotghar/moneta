package app.moneytracker.feature.budget.ui

import app.moneytracker.core.designsystem.format.AmountSign
import app.moneytracker.core.designsystem.format.formatAmount
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.feature.budget.state.ExpectedIncomeUi
import app.moneytracker.feature.budget.state.ExpectedRowUi
import app.moneytracker.feature.budget.state.ExpectedVerdict
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val payday = LocalDate(2026, 11, 30)
private val salaryRow = ExpectedRowUi(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000101")), "Зарплата", "Карта", "payments", payday, Money(850_000, AMD),
)
private val cashbackRow = ExpectedRowUi(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000102")), "Кэшбэк", "Карта", "payments", payday, Money(3_200, AMD),
)
private val transferRow = ExpectedRowUi(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000103")), "Перевод", "Карта", "currency_exchange", payday, Money(1_000, AMD),
)
private val coveredUi = ExpectedIncomeUi(Money(850_000, AMD), listOf(salaryRow), Money(838_810, AMD), ExpectedVerdict.Covers)
private val shortUi = ExpectedIncomeUi(Money(3_200, AMD), listOf(cashbackRow), Money(-7_990, AMD), ExpectedVerdict.Short(Money(-7_990, AMD)))
private val plainUi = ExpectedIncomeUi(Money(3_200, AMD), listOf(cashbackRow), Money(73_200, AMD), null)

class ExpectedTextTest {

    @Test
    fun `WHEN one income is expected EXPECT its title in lower case and its date`() {
        // Prepare
        val expected = "зарплата 30 ноя"

        // Do
        val actual = expectedLead(listOf(salaryRow))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN three incomes are expected EXPECT the first one and how many more`() {
        // Prepare
        val expected = "зарплата 30 ноя и ещё 2"

        // Do
        val actual = expectedLead(listOf(salaryRow, cashbackRow, transferRow))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the expected income covers the overspending EXPECT the verdict that it is covered`() {
        // Prepare
        val expected = "зарплата 30 ноя — перерасход покроется"

        // Do
        val actual = expectedSubline(coveredUi)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the expected income does not cover the overspending EXPECT the verdict with what is missing`() {
        // Prepare
        val expected = "кэшбэк 30 ноя — не покроется, не хватит ${formatAmount(Money(7_990, AMD), AmountSign.None)}"

        // Do
        val actual = expectedSubline(shortUi)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN free money is not negative EXPECT only the lead without a verdict`() {
        // Prepare
        val expected = "кэшбэк 30 ноя"

        // Do
        val actual = expectedSubline(plainUi)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the expected income is short EXPECT the plate with what is left`() {
        // Prepare
        val expected = "Ожидаемого не хватит на перерасход: останется ${formatAmount(Money(-7_990, AMD), AmountSign.Auto)}. " +
            "Уменьшите суммы в конвертах."

        // Do
        val actual = expectedShortAlert(Money(-7_990, AMD))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the sheet is titled EXPECT the month in genitive`() {
        // Prepare
        val expected = "Ожидается до конца ноября"

        // Do
        val actual = expectedSheetTitle(YearMonth(2026, 11))

        // Check
        assertEquals(expected, actual)
    }
}
