package app.moneta.feature.widgets

import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.budget.Envelope
import app.moneta.core.budget.Figure
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val november = YearMonth(2026, 11)
private val startMonth = YearMonth(2026, 1)
private val today = LocalDate(2026, 11, 18)
private val food = CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000f1"))
private val taxi = CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000f2"))

private val zero = Figure(Money(0, AMD), emptyList())
private fun figure(minor: Long) = Figure(Money(minor, AMD), emptyList())

private val envelopeFood = Envelope(food, zero, figure(300_00000), figure(-200_00000), figure(100_00000), zero)
private val envelopeTaxi = Envelope(taxi, zero, figure(100_00000), figure(-30_00000), figure(70_00000), zero)
private val envelopeTaxiRefund = Envelope(taxi, zero, figure(100_00000), figure(5_00000), figure(105_00000), zero)
private val envelopeNegativeAllocation = Envelope(taxi, zero, figure(-50_00000), zero, figure(-50_00000), zero)
private val envelopeTaxiCarryover = Envelope(taxi, figure(50_00000), figure(100_00000), figure(-30_00000), figure(120_00000), zero)
private val envelopeEmpty = Envelope(taxi, zero, zero, zero, zero, zero)

private fun ready(vararg envelopes: Envelope) = BudgetSnapshot.Ready(
    BudgetMonth.Active(november, AMD, startMonth, zero, envelopes.toList(), emptyList()),
)

class PaceInputTest {
    @Test
    fun `WHEN budget is not configured EXPECT empty input`() {
        // Prepare
        val snapshot = BudgetSnapshot.NotConfigured(missingMainCurrency = true, missingStartMonth = true)
        val expected = PaceInput.Empty(november)

        // Do
        val actual = paceInputOf(snapshot, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month is before the budget start EXPECT empty input`() {
        // Prepare
        val snapshot = BudgetSnapshot.Ready(BudgetMonth.BeforeStart(november, AMD, YearMonth(2027, 1), emptyList(), emptyList()))
        val expected = PaceInput.Empty(november)

        // Do
        val actual = paceInputOf(snapshot, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing is allocated EXPECT empty input`() {
        // Prepare
        val snapshot = ready(envelopeEmpty)
        val expected = PaceInput.Empty(november)

        // Do
        val actual = paceInputOf(snapshot, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN several envelopes are allocated EXPECT sums of what they had and spent`() {
        // Prepare
        val snapshot = ready(envelopeFood, envelopeTaxi)
        val expected = PaceInput.Active(november, today, Money(400_00000, AMD), Money(230_00000, AMD))

        // Do
        val actual = paceInputOf(snapshot, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an envelope has a refund EXPECT spent reduced by it`() {
        // Prepare
        val snapshot = ready(envelopeFood, envelopeTaxiRefund)
        val expected = PaceInput.Active(november, today, Money(400_00000, AMD), Money(195_00000, AMD))

        // Do
        val actual = paceInputOf(snapshot, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an envelope has a negative allocation EXPECT it reduces what the envelopes had`() {
        // Prepare
        val snapshot = ready(envelopeFood, envelopeNegativeAllocation)
        val expected = PaceInput.Active(november, today, Money(250_00000, AMD), Money(200_00000, AMD))

        // Do
        val actual = paceInputOf(snapshot, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an envelope has a carryover EXPECT it counts in what the envelopes had`() {
        // Prepare
        val snapshot = ready(envelopeFood, envelopeTaxiCarryover)
        val expected = PaceInput.Active(november, today, Money(450_00000, AMD), Money(230_00000, AMD))

        // Do
        val actual = paceInputOf(snapshot, today)

        // Check
        assertEquals(expected, actual)
    }
}
