package app.moneta.feature.widgets

import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.budget.Envelope
import app.moneta.core.budget.Figure
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val november = YearMonth(2026, 11)
private val today = LocalDate(2026, 11, 18)
private val food = CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000f1"))
private val noMoney = Figure(Money(0, AMD), emptyList())
private val free45k = Figure(Money(45_000_00, AMD), emptyList())
private val allocated = Figure(Money(300_000_00, AMD), emptyList())
private val spentFigure = Figure(Money(-200_000_00, AMD), emptyList())
private val available100k = Figure(Money(100_000_00, AMD), emptyList())
private val card = AccountLine(AccountId(Uuid.parse("00000000-0000-0000-0000-0000000000a1")), "Карта", AccountType.CARD, Money(100_00, AMD))
private val envelope = Envelope(food, noMoney, allocated, spentFigure, available100k, noMoney)

class WidgetDataKeyTest {
    @Test
    fun `WHEN the month is active EXPECT pace and free money from one snapshot`() {
        // Prepare
        val snapshot = BudgetSnapshot.Ready(BudgetMonth.Active(november, AMD, november, free45k, listOf(envelope), emptyList()))
        val expected = WidgetDataKey(
            pace = PaceInput.Active(november, today, Money(300_000_00, AMD), Money(200_000_00, AMD)),
            free = Money(45_000_00, AMD),
        )

        // Do
        val actual = widgetDataKeyOf(snapshot, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the budget is not configured EXPECT empty pace and no free money`() {
        // Prepare
        val snapshot = BudgetSnapshot.NotConfigured(missingMainCurrency = true, missingStartMonth = true)
        val expected = WidgetDataKey(PaceInput.Empty(november), free = null)

        // Do
        val actual = widgetDataKeyOf(snapshot, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the month is before the start EXPECT empty pace and no free money`() {
        // Prepare
        val snapshot = BudgetSnapshot.Ready(BudgetMonth.BeforeStart(november, AMD, YearMonth(2027, 1), emptyList(), emptyList()))
        val expected = WidgetDataKey(PaceInput.Empty(november), free = null)

        // Do
        val actual = widgetDataKeyOf(snapshot, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account lines are equal EXPECT equal keys`() {
        // Prepare
        val snapshot = BudgetSnapshot.NotConfigured(missingMainCurrency = true, missingStartMonth = true)

        // Do
        val first = widgetDataKeyOf(snapshot, today, listOf(card))
        val second = widgetDataKeyOf(snapshot, today, listOf(card.copy()))

        // Check
        assertEquals(first, second)
    }

    @Test
    fun `WHEN an account balance differs by one minor unit EXPECT different keys`() {
        // Prepare
        val snapshot = BudgetSnapshot.NotConfigured(missingMainCurrency = true, missingStartMonth = true)

        // Do
        val first = widgetDataKeyOf(snapshot, today, listOf(card))
        val second = widgetDataKeyOf(snapshot, today, listOf(card.copy(balance = Money(100_01, AMD))))

        // Check
        assertNotEquals(first, second)
    }

    @Test
    fun `WHEN an account is renamed EXPECT different keys`() {
        // Prepare
        val snapshot = BudgetSnapshot.NotConfigured(missingMainCurrency = true, missingStartMonth = true)

        // Do
        val first = widgetDataKeyOf(snapshot, today, listOf(card))
        val second = widgetDataKeyOf(snapshot, today, listOf(card.copy(name = "Зарплатная")))

        // Check
        assertNotEquals(first, second)
    }
}
