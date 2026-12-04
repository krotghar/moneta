package app.moneta.feature.budget.ui

import app.moneta.core.designsystem.mapping.CategoryVisual
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.budget.BreakdownLine
import app.moneta.core.budget.Figure
import app.moneta.core.designsystem.component.EnvelopeNote
import app.moneta.core.designsystem.component.EnvelopeNoteKind
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationKind
import app.moneta.feature.budget.state.EnvelopeUi
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val october = YearMonth(2026, 10)
private val november = YearMonth(2026, 11)
private val cafe = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000031"))
private val card = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))
private val zero = Figure(Money(0, AMD), emptyList())

private val allocated = Figure(Money(1_000_000, AMD), listOf(BreakdownLine.AllocationLine(cafe, november, Money(1_000_000, AMD))))
private val carry = Figure(Money(300_000, AMD), listOf(BreakdownLine.CarryoverLine(cafe, october, Money(300_000, AMD))))
private val spendingLine = BreakdownLine.OperationLine(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000101")), LocalDate(2026, 11, 8), OperationKind.EXPENSE, card, cafe,
    Money(1_250_000, AMD), null, Money(-1_250_000, AMD),
)
private val refundLine = BreakdownLine.OperationLine(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000102")), LocalDate(2026, 11, 9), OperationKind.INCOME, card, cafe,
    Money(120_000, AMD), null, Money(120_000, AMD),
)
private val activity = Figure(Money(-1_130_000, AMD), listOf(spendingLine, refundLine))
private val expected800 = Figure(Money(80_000, AMD), emptyList())

private val greenVisual = CategoryVisual("category", CategoryColor.Green)

private val untouched = EnvelopeUi(cafe, "Кафе", null, false, false, carry, allocated, zero, Figure(Money(1_300_000, AMD), emptyList()), zero, false, false, greenVisual)
private val overspent = EnvelopeUi(cafe, "Кафе", null, false, false, zero, allocated, activity, Figure(Money(-130_000, AMD), emptyList()), zero, true, false, greenVisual)

private val archivedWithCarry = EnvelopeUi(cafe, "Кафе", null, true, false, carry, allocated, zero, Figure(Money(1_300_000, AMD), emptyList()), zero, false, false, greenVisual)

class EnvelopeTextTest {

    @Test
    fun `WHEN envelope is archived EXPECT every caption variant marked as archived`() {
        // Prepare
        val expected = envelopeCaptionVariants(untouched).map { "в архиве · $it" }

        // Do
        val actual = envelopeCaptionVariants(archivedWithCarry)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope has spending EXPECT caption with spent of allocated without refunds`() {
        // Prepare
        val expected = listOf("расход 12 ⁠500 ֏ из 10 ⁠000 ֏", "расход 12 ⁠500 ֏")

        // Do
        val actual = envelopeCaptionVariants(overspent)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope has carryover and no spending EXPECT caption with carryover plus allocation`() {
        // Prepare
        val expected = listOf("перенос 3 ⁠000 ֏ + 10 ⁠000 ֏", "перенос 3 ⁠000 ֏")

        // Do
        val actual = envelopeCaptionVariants(untouched)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amounts have minor units EXPECT whole amounts rounded half away from zero`() {
        // Prepare
        val expected = listOf("1\u2009\u2060000\u00a0֏", "13\u00a0֏", "\u221213\u00a0֏")

        // Do
        val actual = listOf(
            formatAmount(Money(99_950, AMD), AmountSign.Auto, wholeUnits = true),
            formatAmount(Money(1_250, AMD), AmountSign.Auto, wholeUnits = true),
            formatAmount(Money(-1_250, AMD), AmountSign.Auto, wholeUnits = true),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope overspent EXPECT overspent note`() {
        // Prepare
        val expected = EnvelopeNote(EnvelopeNoteKind.Overspent, "перерасход")

        // Do
        val actual = envelopeNote(overspent)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expected recurring exceeds available EXPECT warning with the shortfall`() {
        // Prepare
        val envelope = untouched.copy(
            available = Figure(Money(50_000, AMD), emptyList()),
            expected = expected800,
            expectedExceedsAvailable = true,
        )
        val expected = EnvelopeNote(EnvelopeNoteKind.Warning, "не хватит 300 ֏ на регулярные")

        // Do
        val actual = envelopeNote(envelope)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN recurring expected within available EXPECT planned note`() {
        // Prepare
        val envelope = untouched.copy(expected = expected800)
        val expected = EnvelopeNote(EnvelopeNoteKind.Planned, "ожидается 800 ֏")

        // Do
        val actual = envelopeNote(envelope)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN counts pluralised EXPECT russian forms for one, few and many`() {
        // Prepare
        val expected = listOf("1 операция", "3 операции", "11 операций", "22 операции", "25 операций")

        // Do
        val actual = listOf(1, 3, 11, 22, 25).map { RuDates.plural(it, "операция", "операции", "операций") }

        // Check
        assertEquals(expected, actual)
    }
}
