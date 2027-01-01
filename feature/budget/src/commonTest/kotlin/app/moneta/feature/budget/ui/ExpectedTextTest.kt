package app.moneta.feature.budget.ui

import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationId
import app.moneta.feature.budget.state.ExpectedIncomeUi
import app.moneta.feature.budget.state.ExpectedRowUi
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
private val plainUi = ExpectedIncomeUi(Money(3_200, AMD), listOf(cashbackRow))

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
    fun `WHEN income is expected EXPECT only the lead without a verdict on overspending`() {
        // Prepare
        val expected = "кэшбэк 30 ноя"

        // Do
        val actual = expectedSubline(plainUi)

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

    @Test
    fun `WHEN the date is due EXPECT the badge to say it waits`() {
        // Prepare
        val expected = listOf("ждёт с 28 ноя", "30 ноя")

        // Do
        val actual = listOf(dueBadge(LocalDate(2026, 11, 28), late = true), dueBadge(payday, late = false))

        // Check
        assertEquals(expected, actual)
    }
}
