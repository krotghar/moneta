package app.moneta.feature.budget.ui

import app.moneta.core.designsystem.mapping.CategoryVisual
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.budget.BreakdownLine
import app.moneta.core.budget.Figure
import app.moneta.core.designsystem.content.EnvelopeNote
import app.moneta.core.designsystem.content.EnvelopeNoteKind
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationKind
import app.moneta.feature.budget.state.EnvelopeUi
import app.moneta.feature.budget.state.FreeEffect
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import app.moneta.feature.budget.state.EnvelopeGroupUi
import app.moneta.feature.budget.state.EnvelopeRole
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
    fun `WHEN envelope is archived EXPECT its caption marked as archived`() {
        // Prepare
        val expected = "в архиве · " + envelopeCaption(untouched, november)

        // Do
        val actual = envelopeCaption(archivedWithCarry, november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope has spending and a refund EXPECT caption with spending net of the refund of what was in it`() {
        // Prepare
        val expected = "потрачено 11\u2006\u2060300 из 10\u2006\u2060000"

        // Do
        val actual = envelopeCaption(overspent, november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope has carryover and no spending EXPECT caption with what was left and allocation`() {
        // Prepare
        val expected = "осталось с октября 3\u2006\u2060000 · распределено 10\u2006\u2060000"

        // Do
        val actual = envelopeCaption(untouched, november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope had nothing and was spent from EXPECT only how much was spent`() {
        // Prepare
        val envelope = overspent.copy(allocated = zero, activity = Figure(Money(-1_250_000, AMD), listOf(spendingLine)), available = Figure(Money(-1_250_000, AMD), emptyList()))
        val expected = "потрачено 12\u2006\u2060500"

        // Do
        val actual = envelopeCaption(envelope, november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope has only a refund EXPECT caption with where the money came from`() {
        // Prepare
        val envelope = untouched.copy(activity = Figure(Money(120_000, AMD), listOf(refundLine)))
        val expected = envelopeCaption(untouched, november)

        // Do
        val actual = envelopeCaption(envelope, november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope is empty EXPECT no caption`() {
        // Prepare
        val envelope = untouched.copy(carryover = zero, allocated = zero, available = zero)
        val expected = ""

        // Do
        val actual = envelopeCaption(envelope, november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN group has spending EXPECT caption with spent of what was in the whole group`() {
        // Prepare
        val group = EnvelopeGroupUi(
            cafe, "Группа", listOf(overspent), false, greenVisual, Money(-130_000, AMD), Money(1_000_000, AMD), Money(1_250_000, AMD),
            Money(0, AMD), emptyList(), Money(0, AMD),
        )
        val expected = "потрачено 11\u2006\u2060300 из 10\u2006\u2060000"

        // Do
        val actual = groupCaption(group, november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amounts have minor units EXPECT whole amounts rounded half away from zero`() {
        // Prepare
        val expected = listOf("1\u2006\u2060000\u00a0֏", "13\u00a0֏", "\u221213\u00a0֏")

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
    fun `WHEN subcategory overspending is partly covered EXPECT overspent note with what was covered`() {
        // Prepare
        val envelope = overspent.copy(
            role = EnvelopeRole.Child,
            covered = Figure(Money(50_000, AMD), emptyList()),
        )
        val expected = EnvelopeNote(EnvelopeNoteKind.Overspent, "перерасход · покрыто родителем 500\u00A0֏ из 1\u2006\u2060800\u00A0֏")

        // Do
        val actual = envelopeNote(envelope)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN subcategory overspending is fully covered EXPECT covered note`() {
        // Prepare
        val envelope = untouched.copy(role = EnvelopeRole.Child, covered = Figure(Money(150_000, AMD), emptyList()))
        val expected = EnvelopeNote(EnvelopeNoteKind.Covered, "перерасход 1\u2006\u2060500\u00A0֏ покрыт родителем")

        // Do
        val actual = envelopeNote(envelope)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expected recurring exceeds available but the group envelope covers it EXPECT planned note about the group`() {
        // Prepare
        val envelope = untouched.copy(
            role = EnvelopeRole.Child,
            available = Figure(Money(50_000, AMD), emptyList()),
            expected = expected800,
            groupReserve = Money(100_000, AMD),
            expectedNeedsGroup = true,
        )
        val expected = EnvelopeNote(EnvelopeNoteKind.Planned, "ожидается 800\u00A0֏ — докроет родитель")

        // Do
        val actual = envelopeNote(envelope)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expected recurring exceeds available and the group envelope EXPECT shortfall without the group money`() {
        // Prepare
        val envelope = untouched.copy(
            role = EnvelopeRole.Child,
            available = Figure(Money(50_000, AMD), emptyList()),
            expected = expected800,
            groupReserve = Money(10_000, AMD),
            expectedExceedsAvailable = true,
        )
        val expected = EnvelopeNote(EnvelopeNoteKind.Warning, "не хватит 200\u00A0֏ на регулярные")

        // Do
        val actual = envelopeNote(envelope)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN covered subcategory also lacks money for expected recurring EXPECT the shortfall warning wins`() {
        // Prepare
        val envelope = untouched.copy(
            role = EnvelopeRole.Child,
            available = Figure(Money(0, AMD), emptyList()),
            covered = Figure(Money(150_000, AMD), emptyList()),
            expected = expected800,
            groupReserve = Money(10_000, AMD),
            expectedExceedsAvailable = true,
        )
        val expected = EnvelopeNote(EnvelopeNoteKind.Warning, "не хватит 700\u00A0֏ на регулярные")

        // Do
        val actual = envelopeNote(envelope)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN covered subcategory has expected recurring that the group covers EXPECT planned note about the group`() {
        // Prepare
        val envelope = untouched.copy(
            role = EnvelopeRole.Child,
            covered = Figure(Money(150_000, AMD), emptyList()),
            expected = expected800,
            groupReserve = Money(100_000, AMD),
            expectedNeedsGroup = true,
        )
        val expected = EnvelopeNote(EnvelopeNoteKind.Planned, "ожидается 800\u00A0֏ — докроет родитель")

        // Do
        val actual = envelopeNote(envelope)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one subcategory stays overspent in a collapsed group EXPECT note names it`() {
        // Prepare
        val child = overspent.copy(name = "Интернет", role = EnvelopeRole.Child, available = Figure(Money(-100_000, AMD), emptyList()))
        val expected = EnvelopeNote(EnvelopeNoteKind.Overspent, "Интернет в минусе на 1\u2006\u2060000\u00A0֏, родителю нечем покрыть")

        // Do
        val actual = groupNote(collapsedGroup(listOf(child), uncovered = listOf(child), uncoveredTotal = 100_000), collapsed = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN own envelope is negative in a collapsed group EXPECT note counts its minus with the subcategories`() {
        // Prepare
        val pool = untouched.copy(role = EnvelopeRole.Pool, available = Figure(Money(-50_000, AMD), emptyList()))
        val child = overspent.copy(role = EnvelopeRole.Child, available = Figure(Money(-100_000, AMD), emptyList()))
        val expected = EnvelopeNote(EnvelopeNoteKind.Overspent, "перерасход группы · 1\u2006\u2060500\u00A0֏")

        // Do
        val actual = groupNote(collapsedGroup(listOf(child), uncovered = listOf(child), uncoveredTotal = 100_000, own = pool), collapsed = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN parent covered subcategories in a collapsed group EXPECT covered note`() {
        // Prepare
        val expected = EnvelopeNote(EnvelopeNoteKind.Covered, "покрыл перерасход · 1\u2006\u2060500\u00A0֏")

        // Do
        val actual = groupNote(collapsedGroup(listOf(untouched), uncovered = emptyList(), uncoveredTotal = 0, coveredTotal = 150_000), collapsed = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN own money is negative in an expanded group EXPECT overspent note about direct spending`() {
        // Prepare
        val pool = untouched.copy(role = EnvelopeRole.Pool, available = Figure(Money(-50_000, AMD), emptyList()))
        val expected = EnvelopeNote(EnvelopeNoteKind.Overspent, "перерасход напрямую · 500\u00A0֏")

        // Do
        val actual = groupNote(collapsedGroup(emptyList(), uncovered = emptyList(), uncoveredTotal = 0, own = pool), collapsed = false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only subcategories are overspent in an expanded group EXPECT no note on the parent`() {
        // Prepare
        val child = overspent.copy(name = "Интернет", role = EnvelopeRole.Child, available = Figure(Money(-100_000, AMD), emptyList()))
        val expected: EnvelopeNote? = null

        // Do
        val actual = groupNote(collapsedGroup(listOf(child), uncovered = listOf(child), uncoveredTotal = 100_000), collapsed = false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN own money is negative and subcategories are not in a collapsed group EXPECT overspent note about direct spending`() {
        // Prepare
        val pool = untouched.copy(role = EnvelopeRole.Pool, available = Figure(Money(-50_000, AMD), emptyList()))
        val expected = EnvelopeNote(EnvelopeNoteKind.Overspent, "перерасход напрямую · 500\u00A0֏")

        // Do
        val actual = groupNote(collapsedGroup(emptyList(), uncovered = emptyList(), uncoveredTotal = 0, own = pool), collapsed = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money is taken from the free money EXPECT the plate says how much and what stays`() {
        // Prepare
        val effect = FreeEffect.Take(Money(500_000, AMD), before = Money(12_870_000, AMD), after = Money(12_370_000, AMD))
        val expected = FreePlateUi(
            "Из Свободных уйдёт ${formatAmount(effect.amount, AmountSign.None)}",
            "${formatAmount(effect.before, AmountSign.Auto)} \u2192 ${formatAmount(effect.after, AmountSign.Auto)}",
            "input",
        )

        // Do
        val actual = freePlate(effect)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the amount is not changed EXPECT the plate with one sum`() {
        // Prepare
        val effect = FreeEffect.Unchanged(Money(12_870_000, AMD))
        val expected = FreePlateUi("Сумма не менялась", formatAmount(effect.before, AmountSign.Auto), "account_balance_wallet")

        // Do
        val actual = freePlate(effect)

        // Check
        assertEquals(expected, actual)
    }

    private fun collapsedGroup(
        envelopes: List<EnvelopeUi>,
        uncovered: List<EnvelopeUi>,
        uncoveredTotal: Long,
        coveredTotal: Long = 0,
        own: EnvelopeUi? = null,
    ) =
        EnvelopeGroupUi(
            cafe, "Группа", envelopes, true, greenVisual, null, Money(0, AMD), Money(0, AMD),
            Money(coveredTotal, AMD), uncovered, Money(uncoveredTotal, AMD), own,
        )
}
